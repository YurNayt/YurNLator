#include <atomic>
#include <cassert>
#include <cstdint>
#include <functional>

enum VkResult { VK_SUCCESS, VK_TIMEOUT, VK_NOT_READY, VK_SUBOPTIMAL_KHR, VK_ERROR_DEVICE_LOST };
using VkDevice = int;
using VkSwapchainKHR = int;
using VkSemaphore = int;
using VkFence = int;
constexpr int VK_TRUE = 1, VK_NULL_HANDLE = 0;
struct VkTable {
    std::function<VkResult(int, int, VkFence*, int, uint64_t)> WaitForFences;
    std::function<VkResult(int, int, uint64_t, int, int, uint32_t*)> AcquireNextImageKHR;
};
#include "gpu_surface_wait.h"
GpuCallWatch gpuWatch{};

int main() {
    VkTable vk;
    std::atomic<bool> detached{false}, running{true}, change{false};
    SurfaceWait legacy{detached, running};
    SurfaceWait native{detached, running, &change};
    int calls = 0;
    vk.WaitForFences = [&](int, int, VkFence*, int, uint64_t ns) {
        assert(ns > 0 && ns <= 16000000);
        if (++calls == 2) detached = true;
        return VK_TIMEOUT;
    };
    assert(legacy.fence(vk, 0, 1) == VK_TIMEOUT && calls == 2);
    assert(gpuOldest() == 0);
    detached = false;
    running = false;
    assert(legacy.fence(vk, 0, 1) == VK_TIMEOUT && calls == 2);

    uint32_t index = 0;
    calls = 0;
    uint64_t token = 0;
    vk.AcquireNextImageKHR = [&](int, int, uint64_t ns, int, int, uint32_t* out) {
        assert(ns > 0 && ns <= 16000000);
        if (++calls == 1) {
            token = gpuOldest();
            return VK_NOT_READY;
        }
        if (calls == 2) {
            assert(token && token == gpuOldest());
            change = true;
            return VK_TIMEOUT;
        }
        // A concurrent detach must not hide a successful acquisition.
        *out = 2;
        change = true;
        return VK_SUBOPTIMAL_KHR;
    };
    assert(native.acquire(vk, 0, 0, 0, &index) == VK_TIMEOUT && calls == 2);
    assert(gpuOldest() == 0 && index == 0);
    change = false;
    assert(native.acquire(vk, 0, 0, 0, &index) == VK_SUBOPTIMAL_KHR && index == 2);
    change = false;
    vk.WaitForFences = [](int, int, VkFence*, int, uint64_t) { return VK_ERROR_DEVICE_LOST; };
    assert(native.fence(vk, 0, 1) == VK_ERROR_DEVICE_LOST && gpuStatus(0) == -1);
}
