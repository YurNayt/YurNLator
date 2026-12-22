// Exercise the actual dispatch hooks against deterministic, non-GPU test doubles.
#include "vk_errors.cpp"
#include <cassert>
#include <fstream>

static std::string readLog() {
    std::ifstream in(std::string(getenv("YURN_VK_ERROR_PREFIX")) + "-" + std::to_string(getpid()) + ".log");
    return std::string(std::istreambuf_iterator<char>(in), {});
}

static bool exhaust;
static int writes;
static VkResult waitResult = VK_TIMEOUT;
static VkResult resetResult = VK_SUCCESS;

int main() {
    assert(enabled && getenv("YURN_VK_ERROR_PREFIX"));
    int dispatch;
    void *devKey = &dispatch, *queueKey = &dispatch, *cbKey = &dispatch;
    auto device = reinterpret_cast<VkDevice>(&devKey);
    auto queue = reinterpret_cast<VkQueue>(&queueKey);
    auto cb = reinterpret_cast<VkCommandBuffer>(&cbKey);
    auto &d = devices[devKey];
    d.vkCreateDescriptorPool = [](VkDevice, const VkDescriptorPoolCreateInfo *, const VkAllocationCallbacks *,
                                  VkDescriptorPool *out) { *out = (VkDescriptorPool)0x111; return VK_SUCCESS; };
    d.vkAllocateDescriptorSets = [](VkDevice, const VkDescriptorSetAllocateInfo *, VkDescriptorSet *out) {
        if (exhaust) return VK_ERROR_OUT_OF_POOL_MEMORY;
        *out = (VkDescriptorSet)0x222;
        return VK_SUCCESS;
    };
    d.vkResetDescriptorPool = [](VkDevice, VkDescriptorPool, VkDescriptorPoolResetFlags) { return resetResult; };
    d.vkAllocateCommandBuffers = [](VkDevice, const VkCommandBufferAllocateInfo *, VkCommandBuffer *) {
        return VK_SUCCESS;
    };
    d.vkUpdateDescriptorSets = [](VkDevice, uint32_t, const VkWriteDescriptorSet *, uint32_t,
                                  const VkCopyDescriptorSet *) { ++writes; };
    d.vkCmdBindDescriptorSets = [](VkCommandBuffer, VkPipelineBindPoint, VkPipelineLayout, uint32_t,
                                   uint32_t, const VkDescriptorSet *, uint32_t, const uint32_t *) {};
    d.vkQueueSubmit = [](VkQueue, uint32_t, const VkSubmitInfo *, VkFence) { return VK_SUCCESS; };
    d.vkQueueSubmit2KHR = [](VkQueue, uint32_t, const VkSubmitInfo2 *, VkFence) { return VK_SUCCESS; };
    d.vkWaitForFences = [](VkDevice, uint32_t, const VkFence *, VkBool32, uint64_t) { return waitResult; };
    d.vkResetFences = [](VkDevice, uint32_t, const VkFence *) { return VK_SUCCESS; };
    d.vkFreeDescriptorSets = [](VkDevice, VkDescriptorPool, uint32_t, const VkDescriptorSet *) { return VK_SUCCESS; };
    d.vkDestroyDescriptorPool = [](VkDevice, VkDescriptorPool, const VkAllocationCallbacks *) {};
#define CALL(cmd) Hook<PFN_##cmd, &Device::cmd>::call
    VkDescriptorPool pool{};
    VkDescriptorPoolCreateInfo ci{};
    ci.maxSets = 1;
    assert(CALL(vkCreateDescriptorPool)(device, &ci, nullptr, &pool) == VK_SUCCESS);
    VkDescriptorSetAllocateInfo ai{};
    VkDescriptorSetLayout layout = (VkDescriptorSetLayout)0x333;
    ai.descriptorPool = pool;
    ai.pSetLayouts = &layout;
    ai.descriptorSetCount = 1;
    VkDescriptorSet set{};
    assert(CALL(vkAllocateDescriptorSets)(device, &ai, &set) == VK_SUCCESS);
    exhaust = true;
    assert(CALL(vkAllocateDescriptorSets)(device, &ai, nullptr) == VK_ERROR_OUT_OF_POOL_MEMORY);
    const auto first = readLog();
    assert(first.find("pool=0x111 pool_epoch=1 maxSets=1 liveSets=1 requested=1") != std::string::npos);
    assert(CALL(vkAllocateDescriptorSets)(device, &ai, nullptr) == VK_ERROR_OUT_OF_POOL_MEMORY);
    assert(readLog() == first);
    assert(CALL(vkResetDescriptorPool)(device, pool, 0) == VK_SUCCESS);
    exhaust = false;
    assert(CALL(vkAllocateDescriptorSets)(device, &ai, &set) == VK_SUCCESS);
    VkWriteDescriptorSet w{};
    w.dstSet = set;
    CALL(vkUpdateDescriptorSets)(device, 1, &w, 0, nullptr);
    assert(writes == 1);
    VkCommandBufferAllocateInfo ca{};
    ca.commandBufferCount = 1;
    assert(CALL(vkAllocateCommandBuffers)(device, &ca, &cb) == VK_SUCCESS);
    CALL(vkCmdBindDescriptorSets)(cb, VK_PIPELINE_BIND_POINT_GRAPHICS, nullptr, 0, 1, &set, 0, nullptr);
    d.vkCreateBuffer = [](VkDevice, const VkBufferCreateInfo *, const VkAllocationCallbacks *, VkBuffer *out) {
        *out = (VkBuffer)0x777;
        return VK_SUCCESS;
    };
    d.vkBindBufferMemory = [](VkDevice, VkBuffer, VkDeviceMemory, VkDeviceSize) { return VK_SUCCESS; };
    d.vkCmdBindVertexBuffers = [](VkCommandBuffer, uint32_t, uint32_t, const VkBuffer *, const VkDeviceSize *) {};
    d.vkCmdBindIndexBuffer = [](VkCommandBuffer, VkBuffer, VkDeviceSize, VkIndexType) {};
    d.vkCmdDrawIndexedIndirect = [](VkCommandBuffer, VkBuffer, VkDeviceSize, uint32_t, uint32_t) {};
    d.vkCmdDispatch = [](VkCommandBuffer, uint32_t, uint32_t, uint32_t) {};
    d.vkBeginCommandBuffer = [](VkCommandBuffer, const VkCommandBufferBeginInfo *) { return VK_SUCCESS; };
    VkBufferCreateInfo bi{};
    bi.size = 4096;
    VkBuffer buffer{};
    assert(CALL(vkCreateBuffer)(device, &bi, nullptr, &buffer) == VK_SUCCESS);
    assert(CALL(vkBindBufferMemory)(device, buffer, (VkDeviceMemory)0x888, 128) == VK_SUCCESS);
    VkDeviceSize offset = 32;
    CALL(vkCmdBindVertexBuffers)(cb, 0, 1, &buffer, &offset);
    CALL(vkCmdBindIndexBuffer)(cb, buffer, 64, VK_INDEX_TYPE_UINT32);
    CALL(vkCmdDispatch)(cb, 1, 2, 3);
    CALL(vkCmdDrawIndexedIndirect)(cb, buffer, 128, 2, 20);
    VkSubmitInfo submit{};
    submit.commandBufferCount = 1;
    submit.pCommandBuffers = &cb;
    VkFence fence = (VkFence)0x444;
    assert(CALL(vkQueueSubmit)(queue, 1, &submit, fence) == VK_SUCCESS);
    // Re-recording must not mutate the snapshot already stored for the first fence.
    assert(CALL(vkBeginCommandBuffer)(cb, nullptr) == VK_SUCCESS);
    CALL(vkCmdBindDescriptorSets)(cb, VK_PIPELINE_BIND_POINT_GRAPHICS, nullptr, 0, 1, &set, 0, nullptr);
    VkCommandBufferSubmitInfo command{};
    command.commandBuffer = cb;
    VkSubmitInfo2 submit2{};
    submit2.commandBufferInfoCount = 1;
    submit2.pCommandBufferInfos = &command;
    VkFence other = (VkFence)0x555;
    assert(CALL(vkQueueSubmit2KHR)(queue, 1, &submit2, other) == VK_SUCCESS);
    // Keep an unrelated newer submit, then evict both submits from the ring.
    for (int i = 0; i < 520; ++i)
        assert(CALL(vkWaitForFences)(device, 1, &fence, VK_TRUE, 1) == VK_TIMEOUT);
    assert(readLog() == first);
    waitResult = VK_ERROR_DEVICE_LOST;
    assert(CALL(vkWaitForFences)(device, 1, &fence, VK_TRUE, 1) == waitResult);
    auto lost = readLog().substr(first.size());
    assert(lost.find("fence=0x444 submit_seq=16") != std::string::npos);
    auto drawLine = lost.find("CMD cmd_seq=15 vkCmdDrawIndexedIndirect");
    assert(drawLine != std::string::npos);
    auto draw = lost.substr(drawLine, lost.find('\n', drawLine) - drawLine);
    assert(draw.find(" begin_ns=") != std::string::npos && draw.find(" begin_ns=0 ") == std::string::npos);
    assert(draw.find(" end_ns=") != std::string::npos && draw.find(" tid=") != std::string::npos);
    assert(lost.find("draws=1 indexed=1 indirectDraws=1 dispatches=1 last_work_seq=15") != std::string::npos);
    assert(lost.find("ib=0x777 vb0=0x777") != std::string::npos);
    assert(lost.find("UPDATE update_seq=7 writes=1") != std::string::npos);
    assert(lost.find("bind_seq=9 set=0x222 pool=0x111 pool_epoch=5 alloc_seq=6 submit_update_seq=7 update_seq=7") != std::string::npos);
    assert(lost.find("pool_fail_seq=4 failed_pool=0x111 failed_epoch=1 failed_live=1 failed_requested=1 next_alloc_seq=6") != std::string::npos);
    assert(CALL(vkResetFences)(device, 1, &fence) == VK_SUCCESS);
    assert(CALL(vkFreeDescriptorSets)(device, pool, 1, &set) == VK_SUCCESS);
    CALL(vkDestroyDescriptorPool)(device, pool, nullptr);
    waitResult = VK_ERROR_OUT_OF_HOST_MEMORY;
    const VkFence both[] = { fence, other };
    assert(CALL(vkWaitForFences)(device, 2, both, VK_FALSE, 1) == waitResult);
    auto last = readLog().substr(first.size() + lost.size());
    assert(last.find("fence=0x444 submit_seq=0 fence=0x555 submit_seq=19") != std::string::npos);
    assert(last.find("draws=0 indexed=0 indirectDraws=0 dispatches=0") != std::string::npos);
    assert(last.find("unresolved=1") != std::string::npos);
    assert(last.find("vkDestroyDescriptorPool void") != std::string::npos);
}
