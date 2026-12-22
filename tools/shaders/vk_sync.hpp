#pragma once

// Included inside Resources. Timeline values in legacy submissions are parallel
// arrays. Entries for binary semaphores are ignored by Vulkan.
private:
    std::unordered_map<Id, Id> timeline;
    void semaphore(Details &d, const char *role, VkSemaphore sem, const uint64_t *value) const {
        d.handle(role, id(sem));
        auto it = timeline.find(id(sem));
        if (it != timeline.end()) {
            d.add("timeline_seq", it->second);
            if (value) d.add("value", *value);
        }
    }
    static const VkBaseInStructure *extension(const void *next, VkStructureType type) {
        auto p = static_cast<const VkBaseInStructure *>(next);
        while (p && p->sType != type) p = p->pNext;
        return p;
    }
    void syncInfo(Details &d, const VkSubmitInfo &info) const {
        auto t = reinterpret_cast<const VkTimelineSemaphoreSubmitInfo *>(
            extension(info.pNext, VK_STRUCTURE_TYPE_TIMELINE_SEMAPHORE_SUBMIT_INFO));
        for (uint32_t j = 0; j < info.waitSemaphoreCount && !d.truncated; ++j) {
            semaphore(d, "wait", info.pWaitSemaphores[j],
                      t && j < t->waitSemaphoreValueCount ? &t->pWaitSemaphoreValues[j] : nullptr);
            d.handle("waitStage", info.pWaitDstStageMask[j]);
        }
        for (uint32_t j = 0; j < info.signalSemaphoreCount && !d.truncated; ++j)
            semaphore(d, "signal", info.pSignalSemaphores[j],
                      t && j < t->signalSemaphoreValueCount ? &t->pSignalSemaphoreValues[j] : nullptr);
    }
    void syncInfo(Details &d, const VkSubmitInfo2 &info) const {
        for (uint32_t j = 0; j < info.waitSemaphoreInfoCount && !d.truncated; ++j) {
            const auto &s = info.pWaitSemaphoreInfos[j];
            semaphore(d, "wait", s.semaphore, &s.value);
            d.handle("waitStage", s.stageMask);
        }
        for (uint32_t j = 0; j < info.signalSemaphoreInfoCount && !d.truncated; ++j) {
            const auto &s = info.pSignalSemaphoreInfos[j];
            semaphore(d, "signal", s.semaphore, &s.value);
            d.handle("signalStage", s.stageMask);
        }
    }
public:
    void track(Details &d, VkResult r, Id seq, VkDevice, const VkSemaphoreCreateInfo *info,
               const VkAllocationCallbacks *, VkSemaphore *out) {
        if (r != VK_SUCCESS) return;
        d.handle("semaphore", id(*out));
        auto t = reinterpret_cast<const VkSemaphoreTypeCreateInfo *>(
            extension(info->pNext, VK_STRUCTURE_TYPE_SEMAPHORE_TYPE_CREATE_INFO));
        if (t && t->semaphoreType == VK_SEMAPHORE_TYPE_TIMELINE) {
            room(timeline, 16384, d);
            timeline[id(*out)] = seq;
            d.add("initialValue", t->initialValue);
        } else timeline.erase(id(*out));
    }
    void track(Details &d, VkResult, Id, VkDevice, VkSemaphore sem, const VkAllocationCallbacks *) {
        semaphore(d, "semaphore", sem, nullptr);
        timeline.erase(id(sem));
    }
    void track(Details &d, VkResult r, Id, VkDevice, VkSemaphore sem, uint64_t *value) {
        semaphore(d, "counter", sem, r == VK_SUCCESS ? value : nullptr);
    }
    void track(Details &d, VkResult, Id, VkDevice, const VkSemaphoreSignalInfo *info) {
        semaphore(d, "signal", info->semaphore, &info->value);
    }
    void track(Details &d, VkResult, Id, VkDevice, const VkSemaphoreWaitInfo *info, uint64_t timeout) {
        d.add("timeout_ns", timeout);
        d.add("flags", info->flags);
        for (uint32_t i = 0; i < info->semaphoreCount && !d.truncated; ++i)
            semaphore(d, "wait", info->pSemaphores[i], &info->pValues[i]);
    }
