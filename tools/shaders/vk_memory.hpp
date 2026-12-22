#pragma once

// Included inside Resources. No access to mapped CPU data. Sequence numbers
// distinguish different lifetimes of the same handle. Unknown != destroyed.
private:
    struct Allocation {
        Id created, bytes, type;
        Id mapSeq = 0, offset = 0, length = 0, unmapSeq = 0;
        Id flush = 0, invalidate = 0, lastUse = 0;
    };
    struct MemoryOp {
        Id seq, allocation, offset, length;
        const char *name;
    };
    struct Address {
        Id buffer, created, base, size, allocation, retired;
    };
    struct Warning {
        Id seq, object, offset, length, limit;
        const char *reason;
    };
    VkPhysicalDeviceMemoryProperties properties{};
    std::unordered_map<Id, Allocation> allocations;
    std::unordered_map<Id, Id> retired; // creation sequence -> destruction sequence
    std::deque<MemoryOp> operations;
    std::deque<Address> oldAddresses;
    std::deque<Warning> warnings;
    Id warningCount = 0, addressQueries = 0, discardedRetirements = 0;
    Id lastMemoryOp = 0;

    static bool fits(Id bytes, Id offset, Id size) {
        return offset <= bytes && size <= bytes - offset;
    }
    void warn(Details &d, Id seq, const char *reason, Id object, Id offset, Id size, Id limit) {
        d.add(reason, 1);
        ++warningCount;
        warnings.push_back({seq, object, offset, size, limit, reason});
        if (warnings.size() > 64) warnings.pop_front();
    }
    void retire(Id created, Id seq) {
        if (!created) return;
        if (retired.size() >= 65536) {
            discardedRetirements += retired.size();
            retired.clear();
        }
        retired[created] = seq;
    }
    // Called at dump time only. Destruction after submission can be legal.
    void checkLifetime(FILE *f, const Entry &entry, Id submit) const {
        for (auto &v : entry.details.fields) {
            if (strcmp(v.name, "buffer_seq") && strcmp(v.name, "memory_seq") &&
                strcmp(v.name, "image_seq") && strcmp(v.name, "view_seq") &&
                strcmp(v.name, "pipeline_seq")) continue;
            auto it = retired.find(v.value);
            if (it != retired.end() && it->second < submit)
                fprintf(f, "CHECK retired_before_submit submit_seq=%llu reference_seq=%llu %s=%llu retired_seq=%llu\n",
                        submit, entry.seq, v.name, v.value, it->second);
        }
    }
    Id generation(Id memory) const {
        auto it = allocations.find(memory);
        return it == allocations.end() ? 0 : it->second.created;
    }
    void memoryOp(Id seq, const char *name, Allocation &a, Id offset, Id length) {
        operations.push_back({seq, a.created, offset, length, name});
        lastMemoryOp = seq;
        if (operations.size() > 512) operations.pop_front();
    }
    void memoryRange(Details &d, Id seq, Id memory, Id expected, Id offset, Id length) {
        d.handle("memory", memory);
        d.add("memoryOffset", offset);
        if (!expected) { d.add("memory_unknown", 1); return; }
        d.add("memory_seq", expected);
        auto it = allocations.find(memory);
        if (it == allocations.end() || it->second.created != expected) {
            if (retired.count(expected)) warn(d, seq, "retired_memory", expected, offset, length, 0);
            else d.add("memory_unknown", 1);
            return;
        }
        auto &a = it->second;
        a.lastUse = seq;
        if (!fits(a.bytes, offset, length)) warn(d, seq, "allocation_bounds", expected, offset, length, a.bytes);
    }
    void map(Details &d, VkResult r, Id seq, VkDeviceMemory memory, Id off, Id size, Id flags) {
        d.handle("memory", id(memory));
        d.add("mapOffset", off);
        d.add("mapSize", size);
        d.add("mapFlags", flags);
        auto it = allocations.find(id(memory));
        if (it == allocations.end()) return;
        auto &a = it->second;
        d.add("memory_seq", a.created);
        if (r != VK_SUCCESS) return;
        if (size == VK_WHOLE_SIZE && off <= a.bytes) size = a.bytes - off;
        if (!fits(a.bytes, off, size)) warn(d, seq, "map_bounds", a.created, off, size, a.bytes);
        a.mapSeq = seq;
        a.offset = off;
        a.length = size;
        memoryOp(seq, "map", a, off, size);
    }
    void unmap(Details &d, VkResult r, Id seq, VkDeviceMemory memory) {
        d.handle("memory", id(memory));
        auto it = allocations.find(id(memory));
        if (it == allocations.end()) return;
        auto &a = it->second;
        d.add("memory_seq", a.created);
        if (r != VK_SUCCESS) return;
        a.unmapSeq = seq;
        memoryOp(seq, "unmap", a, a.offset, a.length);
    }
    void printMemory(FILE *f) const {
        fprintf(f, "MEMORY live=%zu types=%u address_queries=%llu checks=%llu discarded_retirements=%llu last_op=%llu\n",
                allocations.size(), properties.memoryTypeCount, addressQueries, warningCount,
                discardedRetirements, lastMemoryOp);
        for (uint32_t i = 0; i < properties.memoryTypeCount; ++i) {
            auto t = properties.memoryTypes[i];
            fprintf(f, "TYPE index=%u heap=%u flags=0x%x visible=%d coherent=%d cached=%d\n",
                    i, t.heapIndex, t.propertyFlags, !!(t.propertyFlags & VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT),
                    !!(t.propertyFlags & VK_MEMORY_PROPERTY_HOST_COHERENT_BIT),
                    !!(t.propertyFlags & VK_MEMORY_PROPERTY_HOST_CACHED_BIT));
        }
        for (const auto &it : allocations) {
            const auto &a = it.second;
            fprintf(f, "ALLOC memory=0x%llx memory_seq=%llu bytes=%llu type=%llu map_seq=%llu mapOffset=%llu mapSize=%llu unmap_seq=%llu flush_seq=%llu invalidate_seq=%llu last_use=%llu\n",
                    it.first, a.created, a.bytes, a.type, a.mapSeq, a.offset, a.length, a.unmapSeq, a.flush, a.invalidate, a.lastUse);
        }
        for (auto &op : operations)
            fprintf(f, "MEM_OP op_seq=%llu op=%s memory_seq=%llu offset=%llu bytes=%llu\n",
                    op.seq, op.name, op.allocation, op.offset, op.length);
        for (auto &w : warnings)
            fprintf(f, "CHECK %s call_seq=%llu object_seq=%llu offset=%llu bytes=%llu limit=%llu\n",
                    w.reason, w.seq, w.object, w.offset, w.length, w.limit);
        auto address = [f](const Address &a) {
            fprintf(f, "BDA buffer=0x%llx buffer_seq=%llu gpu=0x%llx bytes=%llu memory_seq=%llu retired_seq=%llu\n",
                    a.buffer, a.created, a.base, a.size, a.allocation, a.retired);
        };
        for (const auto &it : buffers) {
            auto &b = it.second;
            if (b.gpu) address({it.first, b.created, b.gpu, b.size, b.allocation, 0});
        }
        for (const auto &a : oldAddresses) address(a);
    }

public:
    void setProperties(const VkPhysicalDeviceMemoryProperties &props) { properties = props; }
    void track(Details &d, VkResult r, Id seq, VkDevice, const VkMemoryAllocateInfo *info,
               const VkAllocationCallbacks *, VkDeviceMemory *out) {
        d.add("allocationBytes", info->allocationSize);
        d.add("memoryType", info->memoryTypeIndex);
        if (r != VK_SUCCESS) return;
        d.handle("memory", id(*out));
        room(allocations, 65536, d);
        auto &a = allocations[id(*out)];
        a = {seq, info->allocationSize, info->memoryTypeIndex};
        memoryOp(seq, "allocate", a, 0, a.bytes);
    }
    void track(Details &d, VkResult, Id seq, VkDevice, VkDeviceMemory memory, const VkAllocationCallbacks *) {
        d.handle("memory", id(memory));
        auto it = allocations.find(id(memory));
        if (it == allocations.end()) return;
        d.add("memory_seq", it->second.created);
        retire(it->second.created, seq);
        memoryOp(seq, "free", it->second, 0, it->second.bytes);
        allocations.erase(it);
    }
    void track(Details &d, VkResult r, Id seq, VkDevice, VkDeviceMemory memory, VkDeviceSize off,
               VkDeviceSize size, VkMemoryMapFlags flags, void **) {
        map(d, r, seq, memory, off, size, flags);
    }
    void track(Details &d, VkResult r, Id seq, VkDevice, const VkMemoryMapInfo *info, void **) {
        map(d, r, seq, info->memory, info->offset, info->size, info->flags);
    }
    void track(Details &d, VkResult r, Id seq, VkDevice, VkDeviceMemory memory) {
        unmap(d, r, seq, memory);
    }
    void track(Details &d, VkResult r, Id seq, VkDevice, const VkMemoryUnmapInfo *info) {
        unmap(d, r, seq, info->memory);
    }
    void ranges(Details &d, VkResult r, Id seq, bool flush, VkDevice, uint32_t count,
                const VkMappedMemoryRange *ranges) {
        d.add("rangeCount", count);
        for (uint32_t i = 0; i < count; ++i) {
            const auto &range = ranges[i];
            d.handle("memory", id(range.memory));
            d.add("offset", range.offset);
            d.add("range", range.size);
            auto it = allocations.find(id(range.memory));
            if (it == allocations.end()) continue;
            auto &a = it->second;
            d.add("memory_seq", a.created);
            if (r != VK_SUCCESS) continue;
            Id len = range.size;
            if (a.mapSeq > a.unmapSeq) {
                bool inside = range.offset >= a.offset && range.offset - a.offset <= a.length;
                if (inside && len == VK_WHOLE_SIZE) len = a.length - (range.offset - a.offset);
                if (!inside || !fits(a.length, range.offset - a.offset, len))
                    warn(d, seq, "mapped_bounds", a.created, range.offset, len, a.length);
            } else if (a.unmapSeq) warn(d, seq, "after_unmap", a.created, range.offset, len, a.bytes);
            (flush ? a.flush : a.invalidate) = seq;
            memoryOp(seq, flush ? "flush" : "invalidate", a, range.offset, len);
        }
    }
    void address(Details &d, VkDeviceAddress value, VkDevice, const VkBufferDeviceAddressInfo *info) {
        ++addressQueries;
        d.handle("buffer", id(info->buffer));
        d.handle("gpu", value);
        auto it = buffers.find(id(info->buffer));
        if (it == buffers.end()) return;
        d.add("buffer_seq", it->second.created);
        if (value) it->second.gpu = value;
    }
    template<class Region>
    void copy(Details &d, VkCommandBuffer cb, VkBuffer src, VkBuffer dst, uint32_t count, const Region *regions) {
        d.handle("cb", id(cb));
        d.add("regions", count);
        for (uint32_t i = 0; i < count && !d.truncated; ++i) {
            d.add("copyBytes", regions[i].size);
            d.handle("src", id(src));
            describe(d, src, regions[i].srcOffset, regions[i].size);
            d.handle("dst", id(dst));
            describe(d, dst, regions[i].dstOffset, regions[i].size);
        }
    }
    void track(Details &d, VkResult, Id, VkCommandBuffer cb, VkBuffer src, VkBuffer dst,
               uint32_t count, const VkBufferCopy *regions) {
        copy(d, cb, src, dst, count, regions);
    }
    void track(Details &d, VkResult, Id, VkCommandBuffer cb, const VkCopyBufferInfo2 *info) {
        copy(d, cb, info->srcBuffer, info->dstBuffer, info->regionCount, info->pRegions);
    }
    void track(Details &d, VkResult, Id, VkCommandBuffer cb, VkBuffer dst, VkDeviceSize offset,
               VkDeviceSize bytes, const void *) {
        d.handle("cb", id(cb));
        describe(d, dst, offset, bytes);
        d.add("updateBytes", bytes);
    }
    void track(Details &d, VkResult, Id, VkCommandBuffer cb, VkBuffer dst, VkDeviceSize offset,
               VkDeviceSize bytes, uint32_t) {
        d.handle("cb", id(cb));
        describe(d, dst, offset, bytes);
        d.add("fillBytes", bytes);
    }
