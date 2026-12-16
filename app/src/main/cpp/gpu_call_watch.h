#pragma once
#include <stdint.h>

// One tracker per renderer library. Polling never takes a renderer lock or dereferences
// a context that a concurrent surface teardown could destroy.
typedef struct {
    uint64_t serial;
    uint64_t active[8];
    int lost;
} GpuCallWatch;

extern GpuCallWatch gpuWatch __attribute__((visibility("hidden")));

// Keep in sync with GpuWatchdog.CALLS. The serial distinguishes consecutive identical calls.
enum { GPU_WaitForFences = 1, GPU_QueueSubmit, GPU_QueuePresentKHR,
       GPU_AcquireNextImageKHR, GPU_DeviceWaitIdle, GPU_GetFenceStatus };

static inline int gpuBegin(unsigned op) {
    uint64_t token = (__atomic_add_fetch(&gpuWatch.serial, 1, __ATOMIC_RELAXED) << 8) | op;
    for (int i = 0; i < 8; ++i) {
        uint64_t empty = 0;
        if (__atomic_compare_exchange_n(&gpuWatch.active[i], &empty, token, 0,
                                        __ATOMIC_RELAXED, __ATOMIC_RELAXED)) return i;
    }
    return -1; // Never block a driver call for diagnostics.
}

static inline uint64_t gpuOldest(void) {
    uint64_t oldest = 0;
    for (int i = 0; i < 8; ++i) {
        uint64_t token = __atomic_load_n(&gpuWatch.active[i], __ATOMIC_RELAXED);
        if (token && (!oldest || token < oldest)) oldest = token;
    }
    return oldest;
}

static inline int64_t gpuStatus(int reset) {
    if (reset) __atomic_store_n(&gpuWatch.lost, 0, __ATOMIC_RELEASE);
    if (__atomic_load_n(&gpuWatch.lost, __ATOMIC_ACQUIRE)) return -1;
    return (int64_t)gpuOldest();
}

#define GPU_CALL(table, op, ...) __extension__ ({ \
    int gpuSlot = gpuBegin(GPU_##op); \
    VkResult gpuResult = (table).op(__VA_ARGS__); \
    if (gpuResult == VK_ERROR_DEVICE_LOST) __atomic_store_n(&gpuWatch.lost, 1, __ATOMIC_RELEASE); \
    if (gpuSlot >= 0) __atomic_store_n(&gpuWatch.active[gpuSlot], 0, __ATOMIC_RELAXED); \
    gpuResult; \
})
