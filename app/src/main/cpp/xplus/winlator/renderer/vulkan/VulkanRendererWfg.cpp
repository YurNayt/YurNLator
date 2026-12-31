#include "VulkanRendererContext.h"
#include "../../../../winlator/renderer/vulkan/winfg/winfg_engine.h"
#include "lsfg/vkr_lsfg.h"
#include "wfg/vkr_wfg.h"

void VulkanRendererContext::setFrameGenerationEngine(int engine) {
    std::unique_lock<std::shared_mutex> frameLock(frameMutex);
    std::lock_guard<std::mutex> renderLock(renderMutex);
    // The NativeScreen worker calls configureFrameGeneration immediately afterwards.
    // A switch needs new resources even when multiplier and target stay unchanged.
    if (frameGenEngine != engine) {
        frameGenEngine = engine;
        frameGenEngineChanged = true;
    }
}

bool VulkanRendererContext::prepareWinFg() {
    if (!winFg) {
        winFg = new winfg::Engine();
        if (!winFg->init(vk_, physicalDevice, device, graphicsQueueFamilyIndex, graphicsQueue)) {
            destroyWinFg();
            return false;
        }
    }
    winFg->configure(frameGenMultiplier, 3, winFgPreset, frameGenFlowScale);
    winFg->reset();
    winFgLastSource = UINT64_MAX;
    return winFg->prepare(swapchainExt.width, swapchainExt.height, swapchainFmt);
}

void VulkanRendererContext::destroyWinFg() {
    delete winFg;
    winFg = nullptr;
}

bool VulkanRendererContext::planWinFg(uint32_t& count) {
    const auto source = frameGenSourceFrames.load(std::memory_order_relaxed);
    if (!winFg || source == winFgLastSource) return false;
    winFgLastSource = source;
    count = winFgCount = winFg->plan(frameGenCapacity());
    return true;
}

void VulkanRendererContext::processFrameGeneration(VkCommandBuffer cb, VkImage source,
                                                    uint32_t generatedCount) {
    if (frameGenEngine == 2)
        winFg->process(cb, source, swapchainExt.width, swapchainExt.height, generatedCount);
    else if (frameGenEngine == 1)
        vkr_wfg_process(wfg, cb, source, swapchainExt.width, swapchainExt.height, generatedCount);
    else
        vkr_lsfg_process(frameGen, cb, source, swapchainExt.width, swapchainExt.height, generatedCount);
}

void VulkanRendererContext::generateFrameGeneration(VkCommandBuffer cb, uint32_t generation,
                                                     uint32_t targetIndex, VkImage image,
                                                     VkImageView view) {
    if (frameGenEngine == 2) {
        // Win-FG expects GENERAL on entry. Discard the previous output after its last read.
        transition(cb, image, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_GENERAL,
                   0, VK_ACCESS_SHADER_WRITE_BIT, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT,
                   VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT);
        winFg->generateInto(cb, generation, winFgCount, image, view, swapchainExt.width, swapchainExt.height);
    } else if (frameGenEngine == 1)
        vkr_wfg_generate_into(wfg, cb, generation, image, view, swapchainExt.width, swapchainExt.height);
    else
        vkr_lsfg_generate_into(frameGen, cb, generation, targetIndex, image, view,
                               swapchainExt.width, swapchainExt.height);
}
