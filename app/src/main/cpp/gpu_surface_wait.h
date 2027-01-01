#pragma once
#include "gpu_call_watch.h"
#include <atomic>
#include <chrono>
#include <thread>

// Only interrupt before an image has been acquired. Once acquisition succeeds,
// the normal submit/present path must consume the signalled semaphore.
struct SurfaceWait {
    const std::atomic<bool>& detached;
    const std::atomic<bool>& running;
    // Native X11 owns a separate worker and stops the context's own thread.
    const std::atomic<bool>* surfaceChange = nullptr;

    bool active() const {
        if (detached.load()) return false;
        return surfaceChange ? !surfaceChange->load() : running.load();
    }

    template<class Call>
    VkResult run(unsigned op, Call call) const {
        // Keep one watchdog token across timeouts so a stalled driver remains visible.
        int slot = gpuBegin(op);
        VkResult result = VK_TIMEOUT;
        while (active()) {
            result = call(16'000'000ULL);
            if (result == VK_NOT_READY) {
                std::this_thread::sleep_for(std::chrono::milliseconds(1));
                result = VK_TIMEOUT;
            }
            if (result != VK_TIMEOUT) break;
        }
        if (result == VK_ERROR_DEVICE_LOST) __atomic_store_n(&gpuWatch.lost, 1, __ATOMIC_RELEASE);
        if (slot >= 0) __atomic_store_n(&gpuWatch.active[slot], 0, __ATOMIC_RELEASE);
        return result;
    }

    VkResult fence(VkTable& vk, VkDevice device, VkFence f) const {
        return run(GPU_WaitForFences, [&](uint64_t ns) {
            return vk.WaitForFences(device, 1, &f, VK_TRUE, ns);
        });
    }

    VkResult acquire(VkTable& vk, VkDevice device, VkSwapchainKHR chain,
                     VkSemaphore sem, uint32_t* index) const {
        return run(GPU_AcquireNextImageKHR, [&](uint64_t ns) {
            return vk.AcquireNextImageKHR(device, chain, ns, sem, VK_NULL_HANDLE, index);
        });
    }
};
