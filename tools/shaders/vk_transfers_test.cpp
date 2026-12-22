// Device dispatch without a GPU. Capture a transfer, recycle the image and
// command buffer, then force a loss after the 512-call window has rolled over.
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
    d.vkAllocateCommandBuffers = [](VkDevice, const VkCommandBufferAllocateInfo *, VkCommandBuffer *) {
        return VK_SUCCESS;
    };
    d.vkBeginCommandBuffer = [](VkCommandBuffer, const VkCommandBufferBeginInfo *) { return VK_SUCCESS; };
    d.vkCreateImage = [](VkDevice, const VkImageCreateInfo *, const VkAllocationCallbacks *, VkImage *out) {
        *out = (VkImage)0x123;
        return VK_SUCCESS;
    };
    d.vkDestroyImage = [](VkDevice, VkImage, const VkAllocationCallbacks *) {};
    d.vkBindImageMemory = [](VkDevice, VkImage, VkDeviceMemory, VkDeviceSize) { return VK_SUCCESS; };
    d.vkCreateImageView = [](VkDevice, const VkImageViewCreateInfo *, const VkAllocationCallbacks *, VkImageView *out) {
        *out = (VkImageView)0x456;
        return VK_SUCCESS;
    };
    d.vkCmdBindDescriptorSets = [](VkCommandBuffer, VkPipelineBindPoint, VkPipelineLayout, uint32_t,
                                    uint32_t, const VkDescriptorSet *, uint32_t, const uint32_t *) {};
    d.vkCmdCopyBufferToImage = [](VkCommandBuffer, VkBuffer, VkImage, VkImageLayout, uint32_t,
                                  const VkBufferImageCopy *) {};
    d.vkCmdCopyBufferToImage2KHR = [](VkCommandBuffer, const VkCopyBufferToImageInfo2 *) {};
    d.vkCmdPipelineBarrier2 = [](VkCommandBuffer, const VkDependencyInfo *) {};
    d.vkCreateSemaphore = [](VkDevice, const VkSemaphoreCreateInfo *, const VkAllocationCallbacks *, VkSemaphore *s) {
        *s = (VkSemaphore)0xabc;
        return VK_SUCCESS;
    };
    d.vkQueueSubmit = [](VkQueue, uint32_t, const VkSubmitInfo *, VkFence) { return VK_SUCCESS; };
    d.vkQueueSubmit2 = [](VkQueue, uint32_t, const VkSubmitInfo2 *, VkFence) { return VK_SUCCESS; };
    d.vkWaitSemaphoresKHR = [](VkDevice, const VkSemaphoreWaitInfo *, uint64_t) { return VK_TIMEOUT; };
    d.vkWaitForFences = [](VkDevice, uint32_t, const VkFence *, VkBool32, uint64_t) { return VK_ERROR_DEVICE_LOST; };

    VkCommandBufferAllocateInfo ca{};
    ca.commandBufferCount = 1;
    CALL(vkAllocateCommandBuffers)(dev, &ca, &cb);
    VkImageCreateInfo ci{};
    ci.extent = {512, 64, 1};
    ci.format = VK_FORMAT_BC7_UNORM_BLOCK;
    VkImage image{};
    CALL(vkCreateImage)(dev, &ci, nullptr, &image);
    CALL(vkBindImageMemory)(dev, image, (VkDeviceMemory)0x789, 256);
    VkImageViewCreateInfo vi{};
    vi.image = image;
    VkImageView view{};
    CALL(vkCreateImageView)(dev, &vi, nullptr, &view);
    VkBufferImageCopy copy{};
    copy.imageExtent = ci.extent;
    CALL(vkCmdCopyBufferToImage)(cb, (VkBuffer)0x555, image, VK_IMAGE_LAYOUT_GENERAL, 1, &copy);
    VkBufferImageCopy2 region{};
    region.imageExtent = {128, 16, 1};
    VkCopyBufferToImageInfo2 copy2{};
    copy2.dstImage = image;
    copy2.regionCount = 1;
    copy2.pRegions = &region;
    CALL(vkCmdCopyBufferToImage2KHR)(cb, &copy2);
    VkImageMemoryBarrier2 barrier{};
    barrier.image = image;
    barrier.newLayout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
    barrier.srcStageMask = VK_PIPELINE_STAGE_2_COPY_BIT;
    VkDependencyInfo dep{};
    dep.imageMemoryBarrierCount = 1;
    dep.pImageMemoryBarriers = &barrier;
    CALL(vkCmdPipelineBarrier2)(cb, &dep);
    VkDescriptorSet set = (VkDescriptorSet)0x42;
    for (unsigned i = 0; i < 128; ++i)
        CALL(vkCmdBindDescriptorSets)(cb, VK_PIPELINE_BIND_POINT_GRAPHICS, nullptr, 0, 1, &set, 0, nullptr);
    VkSemaphoreTypeCreateInfo type{};
    type.sType = VK_STRUCTURE_TYPE_SEMAPHORE_TYPE_CREATE_INFO;
    type.semaphoreType = VK_SEMAPHORE_TYPE_TIMELINE;
    VkSemaphoreCreateInfo sc{};
    sc.pNext = &type;
    VkSemaphore sem{};
    CALL(vkCreateSemaphore)(dev, &sc, nullptr, &sem);
    uint64_t value = 9999999999ULL;
    VkTimelineSemaphoreSubmitInfo timeline{};
    timeline.sType = VK_STRUCTURE_TYPE_TIMELINE_SEMAPHORE_SUBMIT_INFO;
    timeline.signalSemaphoreValueCount = 1;
    timeline.pSignalSemaphoreValues = &value;
    VkSubmitInfo submit{};
    submit.pNext = &timeline;
    submit.signalSemaphoreCount = 1;
    submit.pSignalSemaphores = &sem;
    submit.commandBufferCount = 1;
    submit.pCommandBuffers = &cb;
    VkFence fence = (VkFence)0x987;
    CALL(vkQueueSubmit)(queue, 1, &submit, fence);
    VkSemaphoreSubmitInfo wait{};
    wait.semaphore = sem;
    wait.value = value;
    VkSubmitInfo2 second{};
    second.waitSemaphoreInfoCount = 1;
    second.pWaitSemaphoreInfos = &wait;
    CALL(vkQueueSubmit2)(queue, 1, &second, nullptr);

    CALL(vkBeginCommandBuffer)(cb, nullptr);
    CALL(vkDestroyImage)(dev, image, nullptr);
    ci.extent.width = 256;
    CALL(vkCreateImage)(dev, &ci, nullptr, &image);
    Details stale;
    VkDescriptorImageInfo info{};
    info.imageView = view;
    VkWriteDescriptorSet write{};
    write.descriptorType = VK_DESCRIPTOR_TYPE_SAMPLED_IMAGE;
    write.descriptorCount = 1;
    write.pImageInfo = &info;
    d.resources.track(stale, VK_SUCCESS, 1, dev, 1u, (const VkWriteDescriptorSet *)&write,
                      0u, (const VkCopyDescriptorSet *)nullptr);
    bool unknown = false;
    for (auto &field : stale.fields) {
        unknown |= !strcmp(field.name, "unknown_image");
        assert(strcmp(field.name, "width"));
    }
    assert(unknown);
    VkSemaphoreWaitInfo wi{};
    wi.semaphoreCount = 1;
    wi.pSemaphores = &sem;
    wi.pValues = &value;
    for (int i = 0; i < 540; ++i)
        assert(CALL(vkWaitSemaphoresKHR)(dev, &wi, 1) == VK_TIMEOUT);
    auto path = std::string(getenv("YURN_VK_ERROR_PREFIX")) + "-" + std::to_string(getpid()) + ".log";
    assert(access(path.c_str(), F_OK) != 0);
    assert(CALL(vkWaitForFences)(dev, 1, &fence, VK_TRUE, 1) == VK_ERROR_DEVICE_LOST);
    std::ifstream in(path);
    std::string log(std::istreambuf_iterator<char>(in), {});
    for (const char *expected : {"MODULES ", "vkCmdCopyBufferToImage ", "vkCmdCopyBufferToImage2KHR ",
             "width=512", "imageMemory=0x789 imageMemoryOffset=256", "copyWidth=128", "vkCmdPipelineBarrier2 ",
             "oldLayout=0 newLayout=5", "srcStage=0x100000000", "signal=0xabc timeline_seq=", "wait=0xabc timeline_seq=",
             "value=9999999999", "END_SUBMIT missing_commands=0", "vkWaitSemaphoresKHR VkResult=2"})
        assert(log.find(expected) != std::string::npos);
    assert(log.find("truncated=1") == std::string::npos);
    unsigned count = 0;
    for (auto i = log.find("BIND bind_seq="); i != std::string::npos; i = log.find("BIND bind_seq=", i + 1)) ++count;
    assert(count == 128);
}
