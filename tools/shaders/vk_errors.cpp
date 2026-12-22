// Explicit guest Vulkan layer. The loader shares a dispatch key between a device
// and its queues, and between an instance and its physical devices.
#define VK_NO_PROTOTYPES
#include <vulkan/vk_layer.h>
#include <cerrno>
#include "vk_errors.hpp"

namespace {
using namespace yurn_errors;

#define COMMANDS(X) \
    X(vkQueuePresentKHR) \
    X(vkAcquireNextImageKHR) \
    X(vkAcquireNextImage2KHR) \
    X(vkQueueSubmit) \
    X(vkQueueSubmit2) \
    X(vkQueueSubmit2KHR) \
    X(vkWaitForFences) \
    X(vkGetFenceStatus) \
    X(vkCreateGraphicsPipelines) \
    X(vkCreateComputePipelines) \
    X(vkCreateRayTracingPipelinesKHR) \
    X(vkCreateRayTracingPipelinesNV) \
    X(vkCreateDataGraphPipelinesARM) \
    X(vkAllocateMemory) \
    X(vkCreateDescriptorPool) \
    X(vkResetDescriptorPool) \
    X(vkDestroyDescriptorPool) \
    X(vkFreeDescriptorSets) \
    X(vkUpdateDescriptorSets) \
    X(vkCreateImage) \
    X(vkDestroyImage) \
    X(vkCreateImageView) \
    X(vkDestroyImageView) \
    X(vkBindImageMemory) \
    X(vkBindImageMemory2) \
    X(vkBindImageMemory2KHR) \
    X(vkCmdCopyBufferToImage) \
    X(vkCmdCopyBufferToImage2) \
    X(vkCmdCopyBufferToImage2KHR) \
    X(vkCmdPipelineBarrier) \
    X(vkCmdPipelineBarrier2) \
    X(vkCmdPipelineBarrier2KHR) \
    X(vkCreateSemaphore) \
    X(vkDestroySemaphore) \
    X(vkWaitSemaphores) \
    X(vkWaitSemaphoresKHR) \
    X(vkSignalSemaphore) \
    X(vkSignalSemaphoreKHR) \
    X(vkGetSemaphoreCounterValue) \
    X(vkGetSemaphoreCounterValueKHR) \
    X(vkFreeMemory) \
    X(vkMapMemory) \
    X(vkMapMemory2) \
    X(vkMapMemory2KHR) \
    X(vkUnmapMemory) \
    X(vkUnmapMemory2) \
    X(vkUnmapMemory2KHR) \
    X(vkFlushMappedMemoryRanges) \
    X(vkInvalidateMappedMemoryRanges) \
    X(vkGetBufferDeviceAddress) \
    X(vkGetBufferDeviceAddressKHR) \
    X(vkGetBufferDeviceAddressEXT) \
    X(vkCmdCopyBuffer) \
    X(vkCmdCopyBuffer2) \
    X(vkCmdCopyBuffer2KHR) \
    X(vkCmdUpdateBuffer) \
    X(vkCmdFillBuffer) \
    X(vkGetSwapchainImagesKHR) \
    X(vkDestroySwapchainKHR) \
    X(vkCreateShaderModule) \
    X(vkDestroyShaderModule) \
    X(vkDestroyPipeline) \
    X(vkCreateBuffer) \
    X(vkDestroyBuffer) \
    X(vkBindBufferMemory) \
    X(vkBindBufferMemory2) \
    X(vkBindBufferMemory2KHR) \
    X(vkCmdBindPipeline) \
    X(vkCmdBindVertexBuffers) \
    X(vkCmdBindVertexBuffers2) \
    X(vkCmdBindVertexBuffers2EXT) \
    X(vkCmdBindIndexBuffer) \
    X(vkCmdBindIndexBuffer2) \
    X(vkCmdBindIndexBuffer2KHR) \
    X(vkCmdDraw) \
    X(vkCmdDrawIndexed) \
    X(vkCmdDrawIndirect) \
    X(vkCmdDrawIndexedIndirect) \
    X(vkCmdDrawIndirectCount) \
    X(vkCmdDrawIndirectCountKHR) \
    X(vkCmdDrawIndexedIndirectCount) \
    X(vkCmdDrawIndexedIndirectCountKHR) \
    X(vkCmdDispatch) \
    X(vkCmdDispatchBase) \
    X(vkCmdDispatchBaseKHR) \
    X(vkCmdDispatchIndirect) \
    X(vkCmdBindDescriptorSets) \
    X(vkCmdBindDescriptorSets2) \
    X(vkCmdBindDescriptorSets2KHR) \
    X(vkAllocateCommandBuffers) \
    X(vkFreeCommandBuffers) \
    X(vkDestroyCommandPool) \
    X(vkResetCommandPool) \
    X(vkBeginCommandBuffer) \
    X(vkResetCommandBuffer) \
    X(vkCmdExecuteCommands) \
    X(vkResetFences) \
    X(vkDestroyFence) \
    X(vkAllocateDescriptorSets) \
    X(vkCreateSwapchainKHR)

const bool enabled = [] {
    const char *value = getenv("YDC_VK_ERRORS");
    return value && !strcmp(value, "1");
}();

struct Instance {
    VkInstance handle;
    PFN_vkGetInstanceProcAddr next;
    PFN_GetPhysicalDeviceProcAddr physical;
    PFN_vkDestroyInstance destroy;
};
struct Device {
    Resources resources;
    PFN_vkGetDeviceProcAddr next;
    PFN_vkDestroyDevice destroy;
#define FIELD(name) PFN_##name name;
    COMMANDS(FIELD)
#undef FIELD
};

std::mutex tables;
std::map<void *, Instance> instances;
std::map<void *, Device> devices;

void *key(const void *handle) {
    void *result;
    memcpy(&result, handle, sizeof(result));
    return result;
}

template<class T>
T *linkInfo(const void *p, VkStructureType type) {
    for (auto *node = (const VkBaseInStructure *)p; node; node = node->pNext) {
        if (node->sType != type) continue;
        auto *info = (T *)node;
        if (info->function == VK_LAYER_LINK_INFO) return info;
    }
    return nullptr;
}

VKAPI_ATTR VkResult VKAPI_CALL createInstance(const VkInstanceCreateInfo *ci,
        const VkAllocationCallbacks *allocator, VkInstance *out) {
    auto link = linkInfo<VkLayerInstanceCreateInfo>(ci->pNext, VK_STRUCTURE_TYPE_LOADER_INSTANCE_CREATE_INFO);
    if (!link || !link->u.pLayerInfo) return VK_ERROR_INITIALIZATION_FAILED;
    auto layer = link->u.pLayerInfo;
    auto next = layer->pfnNextGetInstanceProcAddr;
    auto physical = layer->pfnNextGetPhysicalDeviceProcAddr;
    link->u.pLayerInfo = layer->pNext;
    auto create = (PFN_vkCreateInstance)next(nullptr, "vkCreateInstance");
    if (!create) return VK_ERROR_INITIALIZATION_FAILED;
    auto result = create(ci, allocator, out);
    if (result == VK_SUCCESS) {
        Instance instance{*out, next, physical, (PFN_vkDestroyInstance)next(*out, "vkDestroyInstance")};
        std::lock_guard<std::mutex> guard(tables);
        instances[key(*out)] = instance;
    }
    return result;
}

VKAPI_ATTR void VKAPI_CALL destroyInstance(VkInstance handle, const VkAllocationCallbacks *allocator) {
    if (!handle) return;
    PFN_vkDestroyInstance destroy;
    {
        std::lock_guard<std::mutex> guard(tables);
        auto it = instances.find(key(handle));
        if (it == instances.end()) return;
        destroy = it->second.destroy;
        instances.erase(it);
    }
    destroy(handle, allocator);
}

VKAPI_ATTR VkResult VKAPI_CALL createDevice(VkPhysicalDevice gpu, const VkDeviceCreateInfo *ci,
        const VkAllocationCallbacks *allocator, VkDevice *out) {
    auto link = linkInfo<VkLayerDeviceCreateInfo>(ci->pNext, VK_STRUCTURE_TYPE_LOADER_DEVICE_CREATE_INFO);
    if (!link || !link->u.pLayerInfo) return VK_ERROR_INITIALIZATION_FAILED;
    VkInstance handle;
    {
        std::lock_guard<std::mutex> guard(tables);
        auto it = instances.find(key(gpu));
        if (it == instances.end()) return VK_ERROR_INITIALIZATION_FAILED;
        handle = it->second.handle;
    }
    auto layer = link->u.pLayerInfo;
    auto next = layer->pfnNextGetDeviceProcAddr;
    auto create = (PFN_vkCreateDevice)layer->pfnNextGetInstanceProcAddr(handle, "vkCreateDevice");
    VkPhysicalDeviceMemoryProperties props{};
    if (enabled) {
        auto query = (PFN_vkGetPhysicalDeviceMemoryProperties)layer->pfnNextGetInstanceProcAddr(
            handle, "vkGetPhysicalDeviceMemoryProperties");
        if (query) query(gpu, &props);
    }
    if (!create) return VK_ERROR_INITIALIZATION_FAILED;
    link->u.pLayerInfo = layer->pNext;
    auto result = create(gpu, ci, allocator, out);
    if (result == VK_SUCCESS) {
        Device d{};
        d.resources.setProperties(props);
        d.next = next;
        d.destroy = (PFN_vkDestroyDevice)next(*out, "vkDestroyDevice");
#define LOAD(name) d.name = (PFN_##name)next(*out, #name);
        COMMANDS(LOAD)
#undef LOAD
        std::lock_guard<std::mutex> guard(tables);
        devices[key(*out)] = std::move(d);
    }
    return result;
}

VKAPI_ATTR void VKAPI_CALL destroyDevice(VkDevice handle, const VkAllocationCallbacks *allocator) {
    if (!handle) return;
    PFN_vkDestroyDevice destroy;
    {
        std::lock_guard<std::mutex> guard(tables);
        auto it = devices.find(key(handle));
        if (it == devices.end()) return;
        destroy = it->second.destroy;
        devices.erase(it);
    }
    destroy(handle, allocator);
}

Recorder recorder(enabled ? getenv("YURN_VK_ERROR_PREFIX") : nullptr);

template<typename Fn, Fn Device::*member> struct Hook;
template<typename Result, typename Handle, typename... Args, Result (VKAPI_PTR *Device::*member)(Handle, Args...)>
struct Hook<Result (VKAPI_PTR *)(Handle, Args...), member> {
    static const char *name;
    static VKAPI_ATTR Result VKAPI_CALL call(Handle handle, Args... args) {
        Resources *resources = nullptr;
        Result (VKAPI_PTR *fn)(Handle, Args...) = nullptr;
        {
            std::lock_guard<std::mutex> guard(tables);
            auto it = devices.find(key(handle));
            if (it != devices.end()) {
                fn = it->second.*member;
                resources = &it->second.resources;
            }
        }
        if (!fn) {
            if constexpr (std::is_void_v<Result>) return;
            else if constexpr (std::is_same_v<Result, VkDeviceAddress>) return 0;
            else return VK_ERROR_EXTENSION_NOT_PRESENT;
        }
        const Ns start = now(CLOCK_MONOTONIC);
        VkResult result = VK_SUCCESS;
        VkDeviceAddress gpuAddress = 0;
        if constexpr (std::is_void_v<Result>) fn(handle, args...);
        else if constexpr (std::is_same_v<Result, VkDeviceAddress>) gpuAddress = fn(handle, args...);
        else result = fn(handle, args...);
        const Ns end = now(CLOCK_MONOTONIC);
        const int saved = errno;
        const VkPresentInfoKHR *present = nullptr;
        if constexpr (std::is_same_v<decltype(fn), PFN_vkQueuePresentKHR>)
            present = (args, ...);
        // Logging must not replace the original result, even under host memory pressure.
        try {
            recorder.record(name, start, end, result, present, [&](Details &details, Ns seq) {
                details.seq = seq;
                details.isVoid = std::is_void_v<Result>;
                // Indexed and non-indexed indirect commands share Vulkan signatures.
                if constexpr (std::is_same_v<decltype(fn), PFN_vkCmdDrawIndirect>)
                    details.indexedIndirect = member == &Device::vkCmdDrawIndexedIndirect;
                if constexpr (std::is_same_v<decltype(fn), PFN_vkCmdDrawIndirectCount>)
                    details.indexedIndirect = member == &Device::vkCmdDrawIndexedIndirectCount ||
                                              member == &Device::vkCmdDrawIndexedIndirectCountKHR;
                if constexpr (std::is_same_v<Result, VkDeviceAddress>) {
                    details.isAddress = true;
                    resources->address(details, gpuAddress, handle, args...);
                } else if constexpr (std::is_same_v<decltype(fn), PFN_vkFlushMappedMemoryRanges>) {
                    resources->ranges(details, result, seq, member == &Device::vkFlushMappedMemoryRanges,
                                      handle, args...);
                } else resources->track(details, result, seq, handle, args...);
                if constexpr (std::is_same_v<Handle, VkCommandBuffer> && std::is_void_v<Result>)
                    resources->remember(handle, seq, name, details);
                if (result == VK_ERROR_DEVICE_LOST) resources->recentFailures(details);
            }, resources);
        } catch (const std::bad_alloc &) {
        }
        errno = saved;
        if constexpr (std::is_same_v<Result, VkDeviceAddress>) return gpuAddress;
        else if constexpr (!std::is_void_v<Result>) return result;
    }
};
#define LABEL(cmd) template<> const char *Hook<PFN_##cmd, &Device::cmd>::name = #cmd;
COMMANDS(LABEL)
#undef LABEL

PFN_vkVoidFunction intercept(const char *name, PFN_vkVoidFunction downstream) {
    if (!downstream) return nullptr;
    if (!strcmp(name, "vkDestroyDevice")) return (PFN_vkVoidFunction)destroyDevice;
    if (!enabled) return downstream;
#define MATCH(cmd) if (!strcmp(name, #cmd)) return (PFN_vkVoidFunction)Hook<PFN_##cmd, &Device::cmd>::call;
    COMMANDS(MATCH)
#undef MATCH
    return downstream;
}

VKAPI_ATTR PFN_vkVoidFunction VKAPI_CALL deviceProc(VkDevice device, const char *name) {
    if (!device) return nullptr;
    if (!strcmp(name, "vkGetDeviceProcAddr")) return (PFN_vkVoidFunction)deviceProc;
    PFN_vkGetDeviceProcAddr next;
    {
        std::lock_guard<std::mutex> guard(tables);
        auto it = devices.find(key(device));
        if (it == devices.end()) return nullptr;
        next = it->second.next;
    }
    return intercept(name, next(device, name));
}

Instance lookup(VkInstance instance) {
    std::lock_guard<std::mutex> guard(tables);
    auto it = instances.find(key(instance));
    return it == instances.end() ? Instance{} : it->second;
}

VKAPI_ATTR PFN_vkVoidFunction VKAPI_CALL instanceProc(VkInstance instance, const char *name) {
    if (!strcmp(name, "vkGetInstanceProcAddr")) return (PFN_vkVoidFunction)instanceProc;
    if (!strcmp(name, "vkCreateInstance")) return (PFN_vkVoidFunction)createInstance;
    if (!instance) return nullptr;
    if (!strcmp(name, "vkGetDeviceProcAddr")) return (PFN_vkVoidFunction)deviceProc;
    if (!strcmp(name, "vkDestroyInstance")) return (PFN_vkVoidFunction)destroyInstance;
    if (!strcmp(name, "vkCreateDevice")) return (PFN_vkVoidFunction)createDevice;
    auto next = lookup(instance).next;
    return next ? intercept(name, next(instance, name)) : nullptr;
}

VKAPI_ATTR PFN_vkVoidFunction VKAPI_CALL physicalProc(VkInstance instance, const char *name) {
    if (!instance) return nullptr;
    auto next = lookup(instance).physical;
    return next ? next(instance, name) : nullptr;
}
} // namespace

extern "C" VK_LAYER_EXPORT VKAPI_ATTR VkResult VKAPI_CALL
vkNegotiateLoaderLayerInterfaceVersion(VkNegotiateLayerInterface *v) {
    if (!v || v->loaderLayerInterfaceVersion < 2) return VK_ERROR_INITIALIZATION_FAILED;
    v->loaderLayerInterfaceVersion = 2;
    v->pfnGetInstanceProcAddr = instanceProc;
    v->pfnGetDeviceProcAddr = deviceProc;
    v->pfnGetPhysicalDeviceProcAddr = physicalProc;
    return VK_SUCCESS;
}
