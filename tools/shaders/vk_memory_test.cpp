// Exercise the actual dispatch path, including non-VkResult return values.
#include "vk_errors.cpp"
#include <cassert>
#include <fstream>

#define CALL(cmd) Hook<PFN_##cmd, &Device::cmd>::call
int main() {
    assert(enabled);
    int dispatch;
    void *dk = &dispatch, *qk = &dispatch, *ck = &dispatch;
    auto dev = reinterpret_cast<VkDevice>(&dk);
    auto queue = reinterpret_cast<VkQueue>(&qk);
    auto cb = reinterpret_cast<VkCommandBuffer>(&ck);
    auto &d = devices[dk];
    VkPhysicalDeviceMemoryProperties props{};
    props.memoryTypeCount = 1;
    props.memoryTypes[0].propertyFlags = VK_MEMORY_PROPERTY_HOST_CACHED_BIT | VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT;
    d.resources.setProperties(props);
    d.vkAllocateMemory = [](VkDevice, const VkMemoryAllocateInfo *, const VkAllocationCallbacks *, VkDeviceMemory *out) {
        *out = (VkDeviceMemory)0x777;
        return VK_SUCCESS;
    };
    d.vkMapMemory2KHR = [](VkDevice, const VkMemoryMapInfo *, void **out) {
        *out = (void *)0xdeadbeef;
        return VK_SUCCESS;
    };
    d.vkFlushMappedMemoryRanges = [](VkDevice, uint32_t, const VkMappedMemoryRange *) { return VK_SUCCESS; };
    d.vkInvalidateMappedMemoryRanges = d.vkFlushMappedMemoryRanges;
    d.vkUnmapMemory = [](VkDevice, VkDeviceMemory) {};
    d.vkFreeMemory = [](VkDevice, VkDeviceMemory, const VkAllocationCallbacks *) {};
    d.vkAllocateCommandBuffers = [](VkDevice, const VkCommandBufferAllocateInfo *, VkCommandBuffer *) {
        return VK_SUCCESS;
    };
    d.vkCreateBuffer = [](VkDevice, const VkBufferCreateInfo *, const VkAllocationCallbacks *, VkBuffer *out) {
        *out = (VkBuffer)0x123;
        return VK_SUCCESS;
    };
    d.vkBindBufferMemory = [](VkDevice, VkBuffer, VkDeviceMemory, VkDeviceSize) { return VK_SUCCESS; };
    d.vkGetBufferDeviceAddressKHR = [](VkDevice, const VkBufferDeviceAddressInfo *) -> VkDeviceAddress {
        return 0x200000001000ULL;
    };
    d.vkDestroyBuffer = [](VkDevice, VkBuffer, const VkAllocationCallbacks *) {};
    d.vkCmdCopyBuffer = [](VkCommandBuffer, VkBuffer, VkBuffer, uint32_t, const VkBufferCopy *) {};
    d.vkCmdCopyBuffer2 = [](VkCommandBuffer, const VkCopyBufferInfo2 *) {};
    d.vkCreateShaderModule = [](VkDevice, const VkShaderModuleCreateInfo *, const VkAllocationCallbacks *, VkShaderModule *out) {
        *out = (VkShaderModule)0xaa;
        return VK_SUCCESS;
    };
    d.vkCreateComputePipelines = [](VkDevice, VkPipelineCache, uint32_t, const VkComputePipelineCreateInfo *,
                                    const VkAllocationCallbacks *, VkPipeline *out) {
        *out = (VkPipeline)0xbb;
        return VK_SUCCESS;
    };
    d.vkCmdBindPipeline = [](VkCommandBuffer, VkPipelineBindPoint, VkPipeline) {};
    d.vkQueueSubmit = [](VkQueue, uint32_t, const VkSubmitInfo *, VkFence) { return VK_SUCCESS; };
    d.vkAcquireNextImageKHR = [](VkDevice, VkSwapchainKHR, uint64_t, VkSemaphore, VkFence, uint32_t *index) {
        *index = 2;
        return VK_SUCCESS;
    };
    d.vkQueuePresentKHR = [](VkQueue, const VkPresentInfoKHR *) { return VK_ERROR_DEVICE_LOST; };

    VkCommandBufferAllocateInfo ca{};
    ca.commandBufferCount = 1;
    CALL(vkAllocateCommandBuffers)(dev, &ca, &cb);
    VkMemoryAllocateInfo ai{};
    ai.allocationSize = 4096;
    VkDeviceMemory mem{};
    CALL(vkAllocateMemory)(dev, &ai, nullptr, &mem);
    VkMemoryMapInfo map{};
    map.memory = mem;
    map.offset = 128;
    map.size = 1024;
    void *host = nullptr;
    assert(CALL(vkMapMemory2KHR)(dev, &map, &host) == VK_SUCCESS && host == (void *)0xdeadbeef);
    VkMappedMemoryRange range{};
    range.memory = mem;
    range.offset = 256;
    range.size = VK_WHOLE_SIZE;
    CALL(vkFlushMappedMemoryRanges)(dev, 1, &range);
    range.offset = 0;
    CALL(vkInvalidateMappedMemoryRanges)(dev, 1, &range);
    VkBufferCreateInfo bi{};
    bi.size = 512;
    VkBuffer buf{};
    CALL(vkCreateBuffer)(dev, &bi, nullptr, &buf);
    CALL(vkBindBufferMemory)(dev, buf, mem, 128);
    VkBufferDeviceAddressInfo address{};
    address.buffer = buf;
    assert(CALL(vkGetBufferDeviceAddressKHR)(dev, &address) == 0x200000001000ULL);
    VkBufferCopy copy{0, 256, 256};
    CALL(vkCmdCopyBuffer)(cb, buf, buf, 1, &copy);
    VkBufferCopy2 region{};
    region.srcOffset = UINT64_MAX - 8;
    region.size = 16;
    VkCopyBufferInfo2 copy2{};
    copy2.srcBuffer = buf;
    copy2.dstBuffer = buf;
    copy2.regionCount = 1;
    copy2.pRegions = &region;
    CALL(vkCmdCopyBuffer2)(cb, &copy2);
    CALL(vkUnmapMemory)(dev, mem);
    CALL(vkFreeMemory)(dev, mem, nullptr);
    CALL(vkAllocateMemory)(dev, &ai, nullptr, &mem);
    CALL(vkCmdCopyBuffer)(cb, buf, buf, 1, &copy);
    CALL(vkDestroyBuffer)(dev, buf, nullptr);
    CALL(vkCreateBuffer)(dev, &bi, nullptr, &buf);
    uint32_t code[] = {0x07230203, 0xdeadbeef};
    VkShaderModuleCreateInfo sm{};
    sm.pCode = code;
    sm.codeSize = sizeof(code);
    VkComputePipelineCreateInfo pc{};
    pc.stage.stage = VK_SHADER_STAGE_COMPUTE_BIT;
    pc.stage.pName = "main";
    CALL(vkCreateShaderModule)(dev, &sm, nullptr, &pc.stage.module);
    VkPipeline pipeline{};
    CALL(vkCreateComputePipelines)(dev, nullptr, 1, &pc, nullptr, &pipeline);
    CALL(vkCmdBindPipeline)(cb, VK_PIPELINE_BIND_POINT_COMPUTE, pipeline);
    auto chain = (VkSwapchainKHR)0x100;
    auto sem = (VkSemaphore)0x222;
    uint32_t index = 0;
    CALL(vkAcquireNextImageKHR)(dev, chain, 123, nullptr, nullptr, &index);
    VkSubmitInfo submit{};
    submit.commandBufferCount = 1;
    submit.pCommandBuffers = &cb;
    submit.signalSemaphoreCount = 1;
    submit.pSignalSemaphores = &sem;
    CALL(vkQueueSubmit)(queue, 1, &submit, nullptr);
    auto path = std::string(getenv("YURN_VK_ERROR_PREFIX")) + "-" + std::to_string(getpid()) + ".log";
    assert(access(path.c_str(), F_OK) != 0);
    VkPresentInfoKHR present{};
    present.waitSemaphoreCount = present.swapchainCount = 1;
    present.pWaitSemaphores = &sem;
    present.pSwapchains = &chain;
    present.pImageIndices = &index;
    assert(CALL(vkQueuePresentKHR)(queue, &present) == VK_ERROR_DEVICE_LOST);
    std::ifstream in(path);
    std::string log(std::istreambuf_iterator<char>(in), {});
    for (auto expected : {"visible=1 coherent=0 cached=1", "op=flush memory_seq=2 offset=256 bytes=896",
            "op=invalidate", "CHECK mapped_bounds", "CHECK retired_memory", "CHECK buffer_bounds",
            "CHECK retired_before_submit", "vkGetBufferDeviceAddressKHR VkDeviceAddress",
            "gpu=0x200000001000 bytes=512 memory_seq=2 retired_seq=15", "shaderStages=0x",
            "WSI op=present", "acquire_seq=20 signal_submit=21", "imageIndex=2", "copyBytes=256"})
        assert(log.find(expected) != std::string::npos);
    assert(log.find("0xdeadbeef") == std::string::npos);
}
