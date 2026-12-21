#pragma once

#include <vulkan/vulkan_core.h>
#include <array>
#include <type_traits>
#include <utility>
#include <cstdio>
#include <unordered_map>
#include <vector>

namespace yurn_errors {
using Id = unsigned long long;
template<class T> inline Id id(T handle) { return (Id)(uintptr_t)handle; }

// Keep numeric data only on the hot path. Never retain pointers to guest arrays.
struct Details {
    struct Field { const char *name; Id value; bool hex; };
    std::vector<Field> fields;
    bool truncated = false;
    bool isVoid = false;

    void clear() {
        fields.clear();
        truncated = isVoid = false;
    }
    void add(const char *name, Id value, bool hex = false) {
        if (fields.size() < 640) fields.push_back({name, value, hex});
        else truncated = true;
    }
    void handle(const char *name, Id value) { add(name, value, true); }
    void print(FILE *f) const {
        for (auto &v : fields)
            fprintf(f, v.hex ? " %s=0x%llx" : " %s=%llu", v.name, v.value);
        if (truncated) fputs(" truncated=1", f);
    }
};

// One per Vulkan device. All mutations run under the recorder lock, after
// the downstream call. The generation is the create/reset sequence number.
class Resources {
    struct Pool { Id epoch, limit, live; };
    struct Set { Id pool, epoch, allocation, update; };
    struct Binding { Id command, set, bind, pool, epoch, allocation, update = 0; };
    struct Command {
        Id pool = 0;
        std::vector<Binding> bindings;
        size_t cursor = 0;
        bool wrapped = false;
        void bind(Binding binding) {
            if (bindings.size() < 32) bindings.push_back(binding);
            else {
                bindings[cursor] = binding;
                cursor = (cursor + 1) % bindings.size();
                wrapped = true;
            }
        }
        void reset() { bindings.clear(); cursor = 0; wrapped = false; }
    };
    struct Submission {
        Id seq, queue;
        std::vector<Id> buffers;
        std::vector<Binding> bindings;
        bool truncated = false;
    };

    struct PoolFailure {
        Id seq, pool, epoch, live, requested, nextAllocation, nextPool;
    };
    std::array<PoolFailure, 8> failures{};
    size_t failureCount = 0;
    std::unordered_map<Id, Pool> pools;
    std::unordered_map<Id, Set> sets;
    std::unordered_map<Id, Command> commands;
    std::unordered_map<Id, Submission> fences;

    // Bound diagnostic memory even for applications with many long-lived objects.
    template<class Map>
    static void room(Map &map, size_t limit, Details &d) {
        if (map.size() >= limit) {
            map.clear();
            d.add("tracking_limit", limit);
        }
    }

    Set *findSet(Id set) {
        auto s = sets.find(set);
        if (s == sets.end()) return nullptr;
        auto p = pools.find(s->second.pool);
        return p != pools.end() && p->second.epoch == s->second.epoch ? &s->second : nullptr;
    }

    void poolInfo(Details &d, Id pool) {
        d.handle("pool", pool);
        auto p = pools.find(pool);
        if (p == pools.end()) return;
        d.add("pool_epoch", p->second.epoch);
        d.add("maxSets", p->second.limit);
        d.add("liveSets", p->second.live);
    }

    void update(Details &d, Id seq, Id dst, uint32_t binding, uint32_t count) {
        if (auto *s = findSet(dst)) s->update = seq;
        d.handle("dstSet", dst);
        d.add("binding", binding);
        d.add("descriptors", count);
    }

    void bind(Details &d, Id seq, VkCommandBuffer cb, VkPipelineLayout layout,
              uint32_t first, uint32_t count, const VkDescriptorSet *list) {
        d.handle("cb", id(cb));
        d.handle("layout", id(layout));
        d.add("firstSet", first);
        d.add("setCount", count);
        auto it = commands.find(id(cb));
        for (uint32_t i = 0; i < count; ++i) {
            auto *s = findSet(id(list[i]));
            d.handle("set", id(list[i]));
            if (s) {
                d.handle("pool", s->pool);
                d.add("alloc_seq", s->allocation);
                d.add("update_seq", s->update);
            }
            if (it != commands.end())
                it->second.bind({id(cb), id(list[i]), seq, s ? s->pool : 0,
                                 s ? s->epoch : 0, s ? s->allocation : 0});
        }
    }

    void submitBuffer(Details &d, Submission &batch, Id cb) {
        d.handle("cb", cb);
        if (batch.buffers.size() < 32) batch.buffers.push_back(cb);
        else batch.truncated = true;
        auto it = commands.find(cb);
        if (it == commands.end()) { batch.truncated = true; return; }
        auto &cmd = it->second;
        batch.truncated |= cmd.wrapped;
        for (size_t i = 0; i < cmd.bindings.size(); ++i) {
            auto &b = cmd.bindings[(cmd.cursor + i) % cmd.bindings.size()];
            if (batch.bindings.size() >= 64) { batch.truncated = true; break; }
            auto snapshot = b;
            auto *s = findSet(b.set);
            if (s && s->allocation == b.allocation) snapshot.update = s->update;
            batch.bindings.push_back(snapshot);
        }
    }

    template<class Info>
    void submit(Details &d, VkResult r, Id seq, VkQueue queue, uint32_t count,
                const Info *infos, VkFence fence) {
        d.handle("queue", id(queue));
        d.handle("fence", id(fence));
        d.add("submitCount", count);
        Submission batch{};
        batch.seq = seq;
        batch.queue = id(queue);
        for (uint32_t i = 0; i < count; ++i) {
            const auto &info = infos[i];
            if constexpr (std::is_same_v<Info, VkSubmitInfo>) {
                for (uint32_t j = 0; j < info.commandBufferCount; ++j)
                    submitBuffer(d, batch, id(info.pCommandBuffers[j]));
            } else {
                for (uint32_t j = 0; j < info.commandBufferInfoCount; ++j)
                    submitBuffer(d, batch, id(info.pCommandBufferInfos[j].commandBuffer));
            }
        }
        if (batch.truncated) d.truncated = true;
        if (r == VK_SUCCESS && fence) {
            room(fences, 256, d);
            fences[id(fence)] = std::move(batch);
        }
    }

    void waiting(Details &d, VkResult r, Id fence) {
        d.handle("fence", fence);
        auto it = fences.find(fence);
        if (it == fences.end()) { d.add("submit_seq", 0); return; }
        auto &batch = it->second;
        d.add("submit_seq", batch.seq);
        d.handle("queue", batch.queue);
        if (r >= 0) return;
        for (Id cb : batch.buffers) d.handle("cb", cb);
        d.truncated |= batch.truncated;
        for (auto &b : batch.bindings) {
            d.handle("bind_cb", b.command);
            d.add("bind_seq", b.bind);
            d.handle("set", b.set);
            d.handle("pool", b.pool);
            d.add("pool_epoch", b.epoch);
            d.add("alloc_seq", b.allocation);
            d.add("submit_update_seq", b.update);
            auto *s = findSet(b.set);
            if (s && s->allocation == b.allocation) d.add("update_seq", s->update);
            else d.add("unresolved", 1);
        }
    }

public:
    // A repeat may have fallen out of the ring by the time the GPU is lost.
    // "next" means chronological order on this device, not proof of a retry.
    void recentFailures(Details &d) const {
        const size_t first = failureCount > failures.size() ? failureCount - failures.size() : 0;
        for (size_t i = first; i < failureCount; ++i) {
            const auto &f = failures[i % failures.size()];
            d.add("pool_fail_seq", f.seq);
            d.handle("failed_pool", f.pool);
            d.add("failed_epoch", f.epoch);
            d.add("failed_live", f.live);
            d.add("failed_requested", f.requested);
            d.add("next_alloc_seq", f.nextAllocation);
            d.handle("next_pool", f.nextPool);
        }
    }

    // Only the intercepted signatures below need additional metadata.
    template<class... Args> void track(Details &, VkResult, Id, Args...) {}

    void track(Details &d, VkResult r, Id seq, VkDevice, const VkDescriptorPoolCreateInfo *info,
               const VkAllocationCallbacks *, VkDescriptorPool *out) {
        d.add("maxSets", info->maxSets);
        d.add("flags", info->flags);
        if (r == VK_SUCCESS) {
            room(pools, 4096, d);
            pools[id(*out)] = {seq, info->maxSets, 0};
            d.handle("pool", id(*out));
            d.add("pool_epoch", seq);
        }
        for (uint32_t i = 0; i < info->poolSizeCount; ++i) {
            d.add("type", info->pPoolSizes[i].type);
            d.add("capacity", info->pPoolSizes[i].descriptorCount);
        }
    }

    void track(Details &d, VkResult r, Id seq, VkDevice, VkDescriptorPool pool, VkDescriptorPoolResetFlags) {
        poolInfo(d, id(pool));
        auto it = pools.find(id(pool));
        if (r == VK_SUCCESS && it != pools.end()) {
            it->second = {seq, it->second.limit, 0};
            d.add("new_epoch", seq);
        }
    }
    void track(Details &d, VkResult, Id, VkDevice, VkDescriptorPool pool, const VkAllocationCallbacks *) {
        poolInfo(d, id(pool));
        pools.erase(id(pool));
    }
    void track(Details &d, VkResult r, Id seq, VkDevice, const VkDescriptorSetAllocateInfo *info,
               VkDescriptorSet *out) {
        const Id pool = id(info->descriptorPool);
        poolInfo(d, pool);
        d.add("requested", info->descriptorSetCount);
        auto it = pools.find(pool);
        if (r == VK_ERROR_OUT_OF_POOL_MEMORY) {
            failures[failureCount++ % failures.size()] = {
                seq, pool, it == pools.end() ? 0 : it->second.epoch, it == pools.end() ? 0 : it->second.live,
                info->descriptorSetCount, 0, 0};
        }
        if (r == VK_SUCCESS) {
            if (it != pools.end()) it->second.live += info->descriptorSetCount;
            for (auto &failure : failures) {
                if (failure.seq && !failure.nextAllocation) {
                    failure.nextAllocation = seq;
                    failure.nextPool = pool;
                }
            }
        }
        for (uint32_t i = 0; i < info->descriptorSetCount; ++i) {
            d.handle("layout", id(info->pSetLayouts[i]));
            if (r != VK_SUCCESS) continue;
            d.handle("set", id(out[i]));
            room(sets, 65536, d);
            if (it != pools.end()) sets[id(out[i])] = {pool, it->second.epoch, seq, 0};
        }
    }
    void track(Details &d, VkResult r, Id, VkDevice, VkDescriptorPool pool,
               uint32_t count, const VkDescriptorSet *list) {
        poolInfo(d, id(pool));
        auto it = pools.find(id(pool));
        for (uint32_t i = 0; i < count; ++i) {
            d.handle("set", id(list[i]));
            if (r == VK_SUCCESS && list[i]) {
                sets.erase(id(list[i]));
                if (it != pools.end() && it->second.live) --it->second.live;
            }
        }
    }
    void track(Details &d, VkResult, Id seq, VkDevice, uint32_t n,
               const VkWriteDescriptorSet *w, uint32_t copies, const VkCopyDescriptorSet *c) {
        d.add("writes", n);
        d.add("copies", copies);
        for (uint32_t i = 0; i < n; ++i) {
            update(d, seq, id(w[i].dstSet), w[i].dstBinding, w[i].descriptorCount);
            d.add("type", w[i].descriptorType);
        }
        for (uint32_t i = 0; i < copies; ++i) {
            d.handle("srcSet", id(c[i].srcSet));
            update(d, seq, id(c[i].dstSet), c[i].dstBinding, c[i].descriptorCount);
        }
    }

    void track(Details &d, VkResult r, Id, VkDevice, const VkCommandBufferAllocateInfo *info, VkCommandBuffer *out) {
        d.handle("cmdPool", id(info->commandPool));
        if (r != VK_SUCCESS) return;
        for (uint32_t i = 0; i < info->commandBufferCount; ++i) {
            room(commands, 4096, d);
            auto &cmd = commands[id(out[i])];
            cmd.pool = id(info->commandPool);
            cmd.reset();
            d.handle("cb", id(out[i]));
        }
    }
    void track(Details &d, VkResult, Id, VkDevice, VkCommandPool pool, uint32_t count, const VkCommandBuffer *list) {
        d.handle("cmdPool", id(pool));
        for (uint32_t i = 0; i < count; ++i) {
            commands.erase(id(list[i]));
            d.handle("cb", id(list[i]));
        }
    }
    void track(Details &d, VkResult, Id, VkDevice, VkCommandPool pool, const VkAllocationCallbacks *) {
        d.handle("cmdPool", id(pool));
        for (auto it = commands.begin(); it != commands.end();)
            if (it->second.pool == id(pool)) it = commands.erase(it);
            else ++it;
    }
    void track(Details &d, VkResult r, Id, VkDevice, VkCommandPool pool, VkCommandPoolResetFlags) {
        d.handle("cmdPool", id(pool));
        if (r == VK_SUCCESS)
            for (auto &entry : commands) if (entry.second.pool == id(pool)) entry.second.reset();
    }
    void track(Details &d, VkResult r, Id, VkCommandBuffer cb, VkCommandBufferResetFlags) {
        d.handle("cb", id(cb));
        auto it = commands.find(id(cb));
        if (r == VK_SUCCESS && it != commands.end()) it->second.reset();
    }
    void track(Details &d, VkResult r, Id seq, VkCommandBuffer cb, const VkCommandBufferBeginInfo *) {
        track(d, r, seq, cb, VkCommandBufferResetFlags{});
    }
    void track(Details &d, VkResult, Id seq, VkCommandBuffer cb, VkPipelineBindPoint point,
               VkPipelineLayout layout, uint32_t first, uint32_t count, const VkDescriptorSet *list,
               uint32_t, const uint32_t *) {
        d.add("bindPoint", point);
        bind(d, seq, cb, layout, first, count, list);
    }
    void track(Details &d, VkResult, Id seq, VkCommandBuffer cb, const VkBindDescriptorSetsInfo *info) {
        d.add("stages", info->stageFlags);
        bind(d, seq, cb, info->layout, info->firstSet, info->descriptorSetCount, info->pDescriptorSets);
    }
    void track(Details &d, VkResult, Id, VkCommandBuffer cb, uint32_t n, const VkCommandBuffer *children) {
        d.handle("cb", id(cb));
        auto parent = commands.find(id(cb));
        for (uint32_t i = 0; i < n; ++i) {
            d.handle("secondary", id(children[i]));
            auto child = commands.find(id(children[i]));
            if (child == commands.end() || parent == commands.end() || child == parent) continue;
            for (auto &binding : child->second.bindings) parent->second.bind(binding);
            parent->second.wrapped |= child->second.wrapped;
        }
    }

    void track(Details &d, VkResult r, Id seq, VkQueue q, uint32_t n, const VkSubmitInfo *info, VkFence f) {
        submit(d, r, seq, q, n, info, f);
    }
    void track(Details &d, VkResult r, Id seq, VkQueue q, uint32_t n, const VkSubmitInfo2 *info, VkFence f) {
        submit(d, r, seq, q, n, info, f);
    }
    void track(Details &d, VkResult r, Id, VkDevice, uint32_t n, const VkFence *list, VkBool32 all, uint64_t timeout) {
        d.add("waitAll", all);
        d.add("timeout_ns", timeout);
        d.add("fenceCount", n);
        for (uint32_t i = 0; i < n; ++i) waiting(d, r, id(list[i]));
    }
    void track(Details &d, VkResult r, Id, VkDevice, VkFence fence) {
        waiting(d, r, id(fence));
    }
    void track(Details &d, VkResult r, Id, VkDevice, uint32_t count, const VkFence *list) {
        for (uint32_t i = 0; i < count; ++i) {
            d.handle("fence", id(list[i]));
            if (r == VK_SUCCESS) fences.erase(id(list[i]));
        }
    }
    void track(Details &d, VkResult, Id, VkDevice, VkFence fence, const VkAllocationCallbacks *) {
        d.handle("fence", id(fence));
        fences.erase(id(fence));
    }
};
} // namespace yurn_errors
