// Standalone fake downstream device. No GPU fault injection or real driver required.
#include "vk_errors.cpp"
#include <cassert>
#include <fstream>
#include <thread>

static VkResult VKAPI_CALL present(VkQueue, const VkPresentInfoKHR *info) {
    if (!info->pResults) return VK_ERROR_OUT_OF_DATE_KHR;
    info->pResults[0] = VK_SUCCESS;
    info->pResults[1] = VK_SUBOPTIMAL_KHR;
    info->pResults[2] = VK_SUBOPTIMAL_KHR;
    return VK_SUCCESS;
}

static VkResult VKAPI_CALL status(VkDevice, VkFence) { return VK_NOT_READY; }
static VkResult VKAPI_CALL waitFor(VkDevice, uint32_t, const VkFence *, VkBool32, uint64_t) {
    return VK_TIMEOUT;
}
static VkResult VKAPI_CALL submit(VkQueue, uint32_t, const VkSubmitInfo *, VkFence) {
    return VK_ERROR_DEVICE_LOST;
}
static PFN_vkVoidFunction VKAPI_CALL next(VkDevice, const char *name) {
    if (!strcmp(name, "vkQueuePresentKHR")) return (PFN_vkVoidFunction)present;
    if (!strcmp(name, "vkQueueSubmit")) return (PFN_vkVoidFunction)submit;
    if (!strcmp(name, "vkGetFenceStatus")) return (PFN_vkVoidFunction)status;
    if (!strcmp(name, "vkWaitForFences")) return (PFN_vkVoidFunction)waitFor;
    return nullptr;
}

static std::string read(const std::string &path) {
    std::ifstream in(path);
    return std::string(std::istreambuf_iterator<char>(in), {});
}

int main() {
    assert(getenv("YURN_VK_ERROR_PREFIX"));
    std::string path = std::string(getenv("YURN_VK_ERROR_PREFIX")) + "-" + std::to_string(getpid()) + ".log";
    assert(access(path.c_str(), F_OK) != 0);
    int dispatch;
    void *devKey = &dispatch, *queueKey = &dispatch;
    auto device = reinterpret_cast<VkDevice>(&devKey);
    auto queue = reinterpret_cast<VkQueue>(&queueKey);
    auto &d = devices[devKey];
    d.next = next;
    d.vkQueuePresentKHR = present;
    d.vkQueueSubmit = submit;
    d.vkWaitForFences = waitFor;
    d.vkGetFenceStatus = status;
    assert(!deviceProc(device, "vkQueueSubmit2KHR"));
#define GET(name) reinterpret_cast<PFN_##name>(deviceProc(device, #name))
    auto query = GET(vkGetFenceStatus);
    auto send = GET(vkQueueSubmit);
    auto show = GET(vkQueuePresentKHR);
    auto wait = GET(vkWaitForFences);
    auto poll = [&] {
        for (int i = 0; i < 300; ++i) assert(query(device, VK_NULL_HANDLE) == VK_NOT_READY);
    };
    std::thread a(poll), b(poll);
    a.join();
    b.join();
    assert(wait(device, 0, nullptr, VK_TRUE, 0) == VK_TIMEOUT);
    assert(access(path.c_str(), F_OK) != 0);
    VkResult results[3]{};
    VkPresentInfoKHR info{};
    info.swapchainCount = 3;
    info.pResults = results;
    assert(show(queue, &info) == VK_SUCCESS && results[1] == VK_SUBOPTIMAL_KHR);
    if (!enabled) {
        assert(send(queue, 0, nullptr, VK_NULL_HANDLE) == VK_ERROR_DEVICE_LOST);
        assert(access(path.c_str(), F_OK) != 0);
        return 0;
    }
    const auto first = read(path);
    assert(first.find("CLOCK_REALTIME=") != std::string::npos);
    assert(first.find("CLOCK_MONOTONIC=") != std::string::npos);
    assert(first.find("seq=90 ") == std::string::npos && first.find("seq=91 ") != std::string::npos);
    assert(first.find("seq=602 mono_ns=") != std::string::npos);
    assert(first.find("vkWaitForFences VkResult=2 VK_TIMEOUT duration_ns=") != std::string::npos);
    assert(first.find("pResults[2]=1000001003(VK_SUBOPTIMAL_KHR)") != std::string::npos);
    assert(first.find("trigger code=1000001003 VK_SUBOPTIMAL_KHR calls=1 repeats=0") != std::string::npos);
    for (int i = 0; i < 10; ++i) assert(show(queue, &info) == VK_SUCCESS);
    assert(read(path) == first);
    info.pResults = nullptr;
    assert(show(queue, &info) == VK_ERROR_OUT_OF_DATE_KHR);
    const auto second = read(path);
    assert(second.find("VK_SUBOPTIMAL_KHR calls=11 repeats=10") != std::string::npos);
    assert(second.find("trigger code=-1000001004 VK_ERROR_OUT_OF_DATE_KHR") != std::string::npos);
    assert(show(queue, &info) == VK_ERROR_OUT_OF_DATE_KHR);
    assert(read(path) == second);
    assert(send(queue, 0, nullptr, VK_NULL_HANDLE) == VK_ERROR_DEVICE_LOST);
    const auto third = read(path);
    assert(third.find("trigger code=-4 VK_ERROR_DEVICE_LOST") != std::string::npos);
    assert(query(device, VK_NULL_HANDLE) == VK_NOT_READY);
    assert(read(path) == third);

    // Check cumulative durations, distinct per-swapchain failures in a single
    // snapshot, duplicate aggregate code, and a positive non-error.
    std::string prefix = std::string(getenv("YURN_VK_ERROR_PREFIX")) + "-batch";
    Recorder batch(prefix.c_str());
    path = prefix + "-" + std::to_string(getpid()) + ".log";
    batch.record("vkGetFenceStatus", 1, 21, VK_NOT_READY);
    batch.record("vkWaitForFences", 30, 80, VK_TIMEOUT);
    batch.record("vkCreateGraphicsPipelines", 82, 102, VK_PIPELINE_COMPILE_REQUIRED);
    assert(access(path.c_str(), F_OK) != 0);
    results[0] = VK_ERROR_OUT_OF_DATE_KHR;
    info.pResults = results;
    batch.record("vkQueuePresentKHR", 105, 117, VK_ERROR_OUT_OF_DATE_KHR, &info);
    const auto combined = read(path);
    assert(combined.find("VK_NOT_READY_ns=20 VK_TIMEOUT_ns=50") != std::string::npos);
    assert(combined.find("VK_ERROR_OUT_OF_DATE_KHR calls=1 repeats=0") != std::string::npos);
    assert(combined.find("VK_SUBOPTIMAL_KHR calls=1 repeats=0") != std::string::npos);
    assert(combined.find("BEGIN", 1) == std::string::npos);
}
