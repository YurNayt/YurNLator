// Local integration smoke test. Use the Android loader as the next dispatch.
#include <vulkan/vulkan.h>
#include <vulkan/vk_layer.h>
#include <cassert>
extern "C" PFN_vkVoidFunction VK_LAYER_fossilize_GetInstanceProcAddr(VkInstance, const char *);
extern "C" PFN_vkVoidFunction VK_LAYER_fossilize_GetDeviceProcAddr(VkDevice, const char *);
#define INST(name) reinterpret_cast<PFN_##name>(VK_LAYER_fossilize_GetInstanceProcAddr(instance, #name))
#define DEV(name) reinterpret_cast<PFN_##name>(VK_LAYER_fossilize_GetDeviceProcAddr(device, #name))
int main() {
    VkInstance instance{};
    VkLayerInstanceLink il{nullptr, vkGetInstanceProcAddr, nullptr};
    VkLayerInstanceCreateInfo link{VK_STRUCTURE_TYPE_LOADER_INSTANCE_CREATE_INFO};
    link.u.pLayerInfo = &il;
    VkApplicationInfo app{VK_STRUCTURE_TYPE_APPLICATION_INFO};
    app.apiVersion = VK_API_VERSION_1_1;
    VkInstanceCreateInfo info{VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO, &link};
    info.pApplicationInfo = &app;
    assert(INST(vkCreateInstance)(&info, nullptr, &instance) == VK_SUCCESS);
    uint32_t n=1;
    VkPhysicalDevice gpu;
    assert(vkEnumeratePhysicalDevices(instance, &n, &gpu) >= 0 && n);
    VkLayerDeviceLink dl{nullptr, vkGetInstanceProcAddr, vkGetDeviceProcAddr};
    VkLayerDeviceCreateInfo deviceLink{VK_STRUCTURE_TYPE_LOADER_DEVICE_CREATE_INFO};
    deviceLink.u.pLayerInfo = &dl;
    float priority = 1;
    VkDeviceQueueCreateInfo queue{VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO};
    queue.queueCount = 1;
    queue.pQueuePriorities = &priority;
    VkDeviceCreateInfo di{VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO, &deviceLink};
    di.queueCreateInfoCount = 1;
    di.pQueueCreateInfos = &queue;
    VkDevice device{};
    assert(INST(vkCreateDevice)(gpu, &di, nullptr, &device) == VK_SUCCESS);
    VkPipelineLayout pl;
    VkPipelineLayoutCreateInfo layout{VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO};
    assert(DEV(vkCreatePipelineLayout)(device, &layout, nullptr, &pl) == VK_SUCCESS);
    const uint32_t code[] = {0x07230203,0x10000,0,6,0,0x20011,1,0x3000e,0,1,
        0x5000f,5,4,0x6e69616d,0,0x60010,4,17,1,1,1,0x20013,1,0x30021,2,1,
        0x50036,1,4,0,2,0x200f8,5,0x100fd,0x10038};
    VkShaderModuleCreateInfo module{VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO};
    module.pCode = code;
    module.codeSize = sizeof(code);

    VkShaderModule sm;
    assert(DEV(vkCreateShaderModule)(device, &module, nullptr, &sm) == VK_SUCCESS);
    VkComputePipelineCreateInfo pipeline{VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO};
    pipeline.layout = pl;
    pipeline.stage.sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
    pipeline.stage.module = sm;
    pipeline.stage.pName = "main";
    pipeline.stage.stage = VK_SHADER_STAGE_COMPUTE_BIT;
    VkPipeline handle;
    assert(DEV(vkCreateComputePipelines)(device, VK_NULL_HANDLE, 1, &pipeline, nullptr, &handle) == VK_SUCCESS);
    vkDestroyPipeline(device, handle, nullptr);
    vkDestroyShaderModule(device, sm, nullptr);
    vkDestroyPipelineLayout(device, pl, nullptr);
    DEV(vkDestroyDevice)(device, nullptr);
    INST(vkDestroyInstance)(instance, nullptr);
}
