#pragma once

#include <vulkan/vulkan_core.h>
#include <array>
#include <cstring>
#include <deque>
#include <memory>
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
    Id seq = 0;
    Id startNs = 0, endNs = 0, threadId = 0;
    bool isAddress = false;
    bool isVoid = false;
    bool indexedIndirect = false;
    size_t limit = 640;

    void clear() {
        limit = 640;
        fields.clear();
        seq = 0;
        truncated = isAddress = isVoid = indexedIndirect = false;
    }
    void add(const char *name, Id value, bool hex = false) {
        if (fields.size() < limit) fields.push_back({name, value, hex});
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
    struct Set { Id pool, epoch, allocation, update, ticket = 0; };
    struct Binding { Id command, set, bind, pool, epoch, allocation, update = 0, ticket = 0; };
    struct Buffer {
        Id created, size, memory, base, allocation = 0, gpu = 0;
    };
    std::unordered_map<Id, Buffer> buffers;
    struct Work {
        Id draws = 0, indexed = 0, indirect = 0, dispatches = 0;
        Id last = 0, source = 0, pipeline = 0, indexBuffer = 0, vertexBuffer = 0;
        void append(const Work &other) {
            draws += other.draws;
            indexed += other.indexed;
            indirect += other.indirect;
            dispatches += other.dispatches;
            if (other.last) {
                last = other.last;
                source = other.source;
                pipeline = other.pipeline;
                indexBuffer = other.indexBuffer;
                vertexBuffer = other.vertexBuffer;
            }
        }
        void print(Details &d) const {
            d.add("draws", draws);
            d.add("indexed", indexed);
            d.add("indirectDraws", indirect);
            d.add("dispatches", dispatches);
            if (!last) return;
            d.add("last_work_seq", last);
            d.handle("work_cb", source);
            d.handle("pipeline", pipeline);
            if (indexBuffer) d.handle("ib", indexBuffer);
            if (vertexBuffer) d.handle("vb0", vertexBuffer);
        }
    };
    struct Entry {
        Id ticket, seq;
        const char *name;
        Details details;
    };
    struct Command {
        std::vector<Id> trace;
        bool incomplete = false;
        void note(Id seq) {
            if (trace.size() < 1024) trace.push_back(seq);
            else incomplete = true;
        }
        Work work;
        Id graphics = 0, compute = 0, ib = 0, vb0 = 0;
        Id pool = 0;
        std::vector<Binding> bindings;
        size_t cursor = 0;
        bool wrapped = false;
        void bind(Binding binding) {
            if (bindings.size() < 256) bindings.push_back(binding);
            else {
                bindings[cursor] = binding;
                cursor = (cursor + 1) % bindings.size();
                wrapped = true;
            }
        }
        void reset() {
            trace.clear();
            incomplete = false;
            bindings.clear();
            cursor = 0;
            wrapped = false;
            work = {};
            graphics = compute = ib = vb0 = 0;
        }
    };
    // A separate bounded archive holds recorded commands across reuse of the
    // same Vulkan handle. Submission snapshots below retain sequence IDs only.
    std::vector<Entry> archive;
    Id lastTicket = 0;
    std::vector<Entry> updates;
    Id updateTicket = 0;
    static void store(Entry &slot, Id ticket, Id seq, const char *name, const Details &details) {
        slot.ticket = 0;
        slot.name = name;
        // Bound retained memory even for very large barrier lists.
        const size_t n = details.fields.size() > 256 ? 256 : details.fields.size();
        slot.details.startNs = details.startNs;
        slot.details.endNs = details.endNs;
        slot.details.threadId = details.threadId;
        slot.details.fields.assign(details.fields.begin(), details.fields.begin() + n);
        slot.details.truncated = details.truncated || n < details.fields.size();
        slot.seq = seq;
        slot.ticket = ticket;
    }
    struct Submission {
        Id seq, queue;
        std::vector<Id> trace;
        std::vector<Id> buffers;
        std::vector<Work> work;
        std::vector<Binding> bindings;
        bool truncated = false;
    };

    struct Recent {
        std::shared_ptr<Submission> batch;
        Details summary;
        VkResult result;
    };
    std::deque<Recent> recent;
    struct PoolFailure {
        Id seq, pool, epoch, live, requested, nextAllocation, nextPool;
    };
    std::array<PoolFailure, 8> failures{};
    size_t failureCount = 0;
    std::unordered_map<Id, Pool> pools;
    std::unordered_map<Id, Set> sets;
    std::unordered_map<Id, Command> commands;
    std::unordered_map<Id, std::shared_ptr<Submission>> fences;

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
        if (auto *s = findSet(dst)) {
            s->update = seq;
            s->ticket = updateTicket;
        }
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
        if (it == commands.end()) {
            batch.truncated = true;
            if (batch.work.size() < 32) batch.work.emplace_back();
            return;
        }
        auto &cmd = it->second;
        cmd.work.print(d);
        if (batch.work.size() < 32) batch.work.push_back(cmd.work);
        batch.truncated |= cmd.wrapped || cmd.incomplete;
        for (Id seq : cmd.trace) {
            if (batch.trace.size() == 2048) { batch.truncated = true; break; }
            batch.trace.push_back(seq);
        }
        for (size_t i = 0; i < cmd.bindings.size(); ++i) {
            auto &b = cmd.bindings[(cmd.cursor + i) % cmd.bindings.size()];
            if (batch.bindings.size() >= 512) { batch.truncated = true; break; }
            auto snapshot = b;
            auto *s = findSet(b.set);
            if (s && s->allocation == b.allocation) {
                snapshot.update = s->update;
                snapshot.ticket = s->ticket;
            }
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
            d.add("submitIndex", i);
            syncInfo(d, info);
            if constexpr (std::is_same_v<Info, VkSubmitInfo>) {
                for (uint32_t j = 0; j < info.commandBufferCount; ++j)
                    submitBuffer(d, batch, id(info.pCommandBuffers[j]));
            } else {
                for (uint32_t j = 0; j < info.commandBufferInfoCount; ++j)
                    submitBuffer(d, batch, id(info.pCommandBufferInfos[j].commandBuffer));
            }
        }
        if (batch.truncated) d.truncated = true;
        auto snapshot = std::make_shared<Submission>(std::move(batch));
        recent.push_back({snapshot, d, r});
        if (recent.size() > 8) recent.pop_front();
        if (r == VK_SUCCESS && fence) {
            room(fences, 256, d);
            fences[id(fence)] = std::move(snapshot);
        }
    }

    void waiting(Details &d, VkResult r, Id fence) {
        d.handle("fence", fence);
        auto it = fences.find(fence);
        if (it == fences.end()) { d.add("submit_seq", 0); return; }
        auto &batch = *it->second;
        d.add("submit_seq", batch.seq);
        d.handle("queue", batch.queue);
        if (r >= 0) return;
        d.limit = 6144;
        for (size_t i = 0; i < batch.buffers.size(); ++i) {
            d.handle("cb", batch.buffers[i]);
            batch.work[i].print(d);
        }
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
    void remember(VkCommandBuffer cb, Id seq, const char *name, const Details &details) {
        auto it = commands.find(id(cb));
        if (it == commands.end()) return;
        if (archive.empty()) archive.resize(4096);
        const Id ticket = ++lastTicket;
        store(archive[ticket % archive.size()], ticket, seq, name, details);
        it->second.note(ticket);
    }

    void printRecent(FILE *f) const {
        printMemory(f);
        printFrames(f);
        std::array<bool, 1024> printed{};
        for (const auto &entry : recent) {
            const auto &batch = *entry.batch;
            fprintf(f, "SUBMIT submit_seq=%llu VkResult=%d", batch.seq, int(entry.result));
            entry.summary.print(f);
            fputc('\n', f);
            size_t missingUpdates = 0;
            for (const auto &b : batch.bindings) {
                fprintf(f, "BIND bind_seq=%llu cb=0x%llx set=0x%llx pool=0x%llx pool_epoch=%llu alloc_seq=%llu submit_update_seq=%llu\n",
                        b.bind, b.command, b.set, b.pool, b.epoch, b.allocation, b.update);
                if (!b.ticket) continue;
                size_t index = b.ticket % updates.size();
                const auto &update = updates[index];
                if (update.ticket != b.ticket) { ++missingUpdates; continue; }
                checkLifetime(f, update, batch.seq);
                if (printed[index]) continue;
                printed[index] = true;
                fprintf(f, "UPDATE update_seq=%llu", update.seq);
                update.details.print(f);
                fputc('\n', f);
            }
            size_t missing = 0;
            for (Id ticket : batch.trace) {
                const auto &slot = archive[ticket % archive.size()];
                if (slot.ticket != ticket) { ++missing; continue; }
                checkLifetime(f, slot, batch.seq);
                fprintf(f, "CMD cmd_seq=%llu %s", slot.seq, slot.name);
                slot.details.print(f);
                fprintf(f, " begin_ns=%llu end_ns=%llu tid=%llu", slot.details.startNs,
                        slot.details.endNs, slot.details.threadId);
                fputc('\n', f);
            }
            fprintf(f, "END_SUBMIT missing_commands=%zu missing_updates=%zu\n", missing, missingUpdates);
        }
    }

#include "vk_sync.hpp"
#include "vk_memory.hpp"
#include "vk_frames.hpp"
#include "vk_transfers.hpp"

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
    void describe(Details &d, VkBuffer buffer, VkDeviceSize offset, Id size = VK_WHOLE_SIZE) {
        d.handle("buffer", id(buffer));
        d.add("offset", offset);
        auto it = buffers.find(id(buffer));
        if (it == buffers.end()) return;
        const auto &b = it->second;
        d.add("buffer_seq", b.created);
        d.add("bytes", b.size);
        if (b.memory) memoryRange(d, d.seq, b.memory, b.allocation, b.base, b.size);
        if (b.gpu) d.handle("gpu", b.gpu);
        if (size == VK_WHOLE_SIZE && offset <= b.size) size = b.size - offset;
        if (!fits(b.size, offset, size)) warn(d, d.seq, "buffer_bounds", b.created, offset, size, b.size);
    }
    void track(Details &d, VkResult r, Id seq, VkDevice, const VkBufferCreateInfo *info,
               const VkAllocationCallbacks *, VkBuffer *out) {
        d.add("bytes", info->size);
        d.add("usage", info->usage);
        if (r != VK_SUCCESS) return;
        room(buffers, 65536, d);
        buffers[id(*out)] = {seq, info->size, 0, 0};
        d.handle("buffer", id(*out));
    }
    void track(Details &d, VkResult, Id seq, VkDevice, VkBuffer buffer, const VkAllocationCallbacks *) {
        d.handle("buffer", id(buffer));
        auto it = buffers.find(id(buffer));
        if (it != buffers.end()) {
            auto &b = it->second;
            retire(b.created, seq);
            if (b.gpu) {
                oldAddresses.push_back({id(buffer), b.created, b.gpu, b.size, b.allocation, seq});
                if (oldAddresses.size() > 1024) oldAddresses.pop_front();
            }
        }
        buffers.erase(id(buffer));
    }
    void track(Details &d, VkResult r, Id, VkDevice, VkBuffer buffer, VkDeviceMemory memory, VkDeviceSize base) {
        auto it = buffers.find(id(buffer));
        if (r == VK_SUCCESS && it != buffers.end()) {
            it->second.memory = id(memory);
            it->second.allocation = generation(id(memory));
            it->second.base = base;
        }
        describe(d, buffer, 0);
    }
    void track(Details &d, VkResult r, Id seq, VkDevice device, uint32_t n, const VkBindBufferMemoryInfo *infos) {
        for (uint32_t i = 0; i < n; ++i)
            track(d, r, seq, device, infos[i].buffer, infos[i].memory, infos[i].memoryOffset);
    }
    void track(Details &d, VkResult, Id, VkCommandBuffer cb, VkPipelineBindPoint point, VkPipeline pipeline) {
        d.handle("cb", id(cb));
        d.add("bindPoint", point);
        pipelineInfo(d, id(pipeline));
        auto it = commands.find(id(cb));
        if (it == commands.end()) return;
        if (point == VK_PIPELINE_BIND_POINT_GRAPHICS) it->second.graphics = id(pipeline);
        if (point == VK_PIPELINE_BIND_POINT_COMPUTE) it->second.compute = id(pipeline);
    }
    void track(Details &d, VkResult, Id, VkCommandBuffer cb, uint32_t first, uint32_t count,
               const VkBuffer *list, const VkDeviceSize *offsets, const VkDeviceSize *sizes = nullptr,
               const VkDeviceSize *strides = nullptr) {
        d.handle("cb", id(cb));
        auto it = commands.find(id(cb));
        if (!first && count && it != commands.end()) it->second.vb0 = id(list[0]);
        for (uint32_t i = 0; i < count && !d.truncated; ++i) {
            d.add("slot", first + i);
            describe(d, list[i], offsets[i], sizes ? sizes[i] : VK_WHOLE_SIZE);
            if (sizes) d.add("range", sizes[i]);
            if (strides) d.add("stride", strides[i]);
        }
    }
    void track(Details &d, VkResult, Id, VkCommandBuffer cb, VkBuffer buffer, VkDeviceSize offset,
               VkDeviceSize size, VkIndexType type) {
        d.handle("cb", id(cb));
        describe(d, buffer, offset, size);
        d.add("range", size);
        d.add("indexType", type);
        auto it = commands.find(id(cb));
        if (it != commands.end()) it->second.ib = id(buffer);
    }
    void track(Details &d, VkResult r, Id seq, VkCommandBuffer cb, VkBuffer buffer, VkDeviceSize offset,
               VkIndexType type) {
        track(d, r, seq, cb, buffer, offset, VkDeviceSize(VK_WHOLE_SIZE), type);
    }
    void work(Details &d, Id seq, VkCommandBuffer cb, bool compute, bool indexed = false, bool indirect = false) {
        d.handle("cb", id(cb));
        auto it = commands.find(id(cb));
        if (it == commands.end()) return;
        auto &cmd = it->second;
        auto &w = cmd.work;
        if (compute) ++w.dispatches;
        else {
            ++w.draws;
            if (indexed) ++w.indexed;
            if (indirect) ++w.indirect;
        }
        w.last = seq;
        w.source = id(cb);
        w.pipeline = compute ? cmd.compute : cmd.graphics;
        w.indexBuffer = indexed ? cmd.ib : 0;
        w.vertexBuffer = compute ? 0 : cmd.vb0;
        pipelineInfo(d, w.pipeline);
        if (indexed) d.handle("ib", w.indexBuffer);
        if (!compute) d.handle("vb0", w.vertexBuffer);
    }
    void track(Details &d, VkResult, Id seq, VkCommandBuffer cb, uint32_t vertices, uint32_t instances,
               uint32_t first, uint32_t base) {
        work(d, seq, cb, false);
        d.add("vertices", vertices);
        d.add("instances", instances);
        d.add("firstVertex", first);
        d.add("firstInstance", base);
    }
    void track(Details &d, VkResult, Id seq, VkCommandBuffer cb, uint32_t indices, uint32_t instances,
               uint32_t first, int32_t vertexOffset, uint32_t base) {
        work(d, seq, cb, false, true);
        d.add("indices", indices);
        d.add("instances", instances);
        d.add("firstIndex", first);
        d.add("vertexOffsetBits", uint32_t(vertexOffset), true);
        d.add("firstInstance", base);
    }
    void track(Details &d, VkResult, Id seq, VkCommandBuffer cb, VkBuffer buffer, VkDeviceSize offset,
               uint32_t count, uint32_t stride) {
        work(d, seq, cb, false, d.indexedIndirect, true);
        describe(d, buffer, offset);
        d.add("drawCount", count);
        d.add("stride", stride);
    }
    void track(Details &d, VkResult, Id seq, VkCommandBuffer cb, VkBuffer buffer, VkDeviceSize offset,
               VkBuffer countBuffer, VkDeviceSize countOffset, uint32_t limit, uint32_t stride) {
        work(d, seq, cb, false, d.indexedIndirect, true);
        describe(d, buffer, offset);
        d.add("maxDrawCount", limit);
        d.add("stride", stride);
        describe(d, countBuffer, countOffset);
    }
    void track(Details &d, VkResult, Id seq, VkCommandBuffer cb, uint32_t x, uint32_t y, uint32_t z) {
        work(d, seq, cb, true);
        d.add("x", x);
        d.add("y", y);
        d.add("z", z);
    }
    void track(Details &d, VkResult r, Id seq, VkCommandBuffer cb, uint32_t bx, uint32_t by, uint32_t bz,
               uint32_t x, uint32_t y, uint32_t z) {
        track(d, r, seq, cb, x, y, z);
        d.add("baseX", bx);
        d.add("baseY", by);
        d.add("baseZ", bz);
    }
    void track(Details &d, VkResult, Id seq, VkCommandBuffer cb, VkBuffer buffer, VkDeviceSize offset) {
        work(d, seq, cb, true);
        describe(d, buffer, offset);
    }

    void track(Details &d, VkResult, Id seq, VkDevice, uint32_t n,
               const VkWriteDescriptorSet *w, uint32_t copies, const VkCopyDescriptorSet *c) {
        if (updates.empty()) updates.resize(1024);
        ++updateTicket;
        d.add("writes", n);
        d.add("copies", copies);
        for (uint32_t i = 0; i < n; ++i) {
            update(d, seq, id(w[i].dstSet), w[i].dstBinding, w[i].descriptorCount);
            const auto &write = w[i];
            d.add("type", write.descriptorType);
            d.add("arrayElement", write.dstArrayElement);
            for (uint32_t j = 0; j < write.descriptorCount && !d.truncated; ++j) {
                switch (write.descriptorType) {
                case VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER:
                case VK_DESCRIPTOR_TYPE_STORAGE_BUFFER:
                case VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER_DYNAMIC:
                case VK_DESCRIPTOR_TYPE_STORAGE_BUFFER_DYNAMIC: {
                    const auto &b = write.pBufferInfo[j];
                    describe(d, b.buffer, b.offset, b.range);
                    d.add("range", b.range);
                    break;
                }
                case VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER:
                case VK_DESCRIPTOR_TYPE_SAMPLED_IMAGE:
                case VK_DESCRIPTOR_TYPE_STORAGE_IMAGE:
                case VK_DESCRIPTOR_TYPE_INPUT_ATTACHMENT:
                    viewInfo(d, id(write.pImageInfo[j].imageView));
                    d.add("imageLayout", write.pImageInfo[j].imageLayout);
                    break;
                default: break;
                }
            }
        }
        for (uint32_t i = 0; i < copies; ++i) {
            d.handle("srcSet", id(c[i].srcSet));
            update(d, seq, id(c[i].dstSet), c[i].dstBinding, c[i].descriptorCount);
        }
        store(updates[updateTicket % updates.size()], updateTicket, seq, "vkUpdateDescriptorSets", d);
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
               uint32_t n, const uint32_t *offsets) {
        for (uint32_t i = 0; i < n && !d.truncated; ++i) d.add("dynamicOffset", offsets[i]);
        d.add("bindPoint", point);
        bind(d, seq, cb, layout, first, count, list);
    }
    void track(Details &d, VkResult, Id seq, VkCommandBuffer cb, const VkBindDescriptorSetsInfo *info) {
        d.add("stages", info->stageFlags);
        for (uint32_t i = 0; i < info->dynamicOffsetCount && !d.truncated; ++i)
            d.add("dynamicOffset", info->pDynamicOffsets[i]);
        bind(d, seq, cb, info->layout, info->firstSet, info->descriptorSetCount, info->pDescriptorSets);
    }
    void track(Details &d, VkResult, Id, VkCommandBuffer cb, uint32_t n, const VkCommandBuffer *children) {
        d.handle("cb", id(cb));
        auto parent = commands.find(id(cb));
        for (uint32_t i = 0; i < n; ++i) {
            d.handle("secondary", id(children[i]));
            auto child = commands.find(id(children[i]));
            if (child == commands.end() || parent == commands.end() || child == parent) continue;
            auto &primary = parent->second;
            primary.work.append(child->second.work);
            primary.graphics = primary.compute = primary.ib = primary.vb0 = 0;
            const auto &secondary = child->second;
            for (Id command : secondary.trace) primary.note(command);
            primary.incomplete |= secondary.incomplete;
            for (size_t j = 0; j < secondary.bindings.size(); ++j)
                primary.bind(secondary.bindings[(secondary.cursor + j) % secondary.bindings.size()]);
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
