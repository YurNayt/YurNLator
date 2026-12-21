// Shared submission and memory helpers for independently selected workloads.
#define MIB (1024u * 1024u)
#define TRY(call) do { int rc = (call); if (rc) return rc; } while (0)
static VkCommandPool commandPool;
static VkCommandBuffer command;
static VkFence completed;
static uint64_t started;
static VkDeviceSize liveBytes;

typedef struct {
    VkBuffer buffer;
    VkDeviceMemory memory;
    uint32_t *words;
    unsigned bytes;
} Buffer;

static int checkpoint(const char *phase, unsigned target) {
    step = target;
    ++request;
    heartbeat(phase);
    // The host commits the checkpoint before acknowledging it. Never proceed on a stale reply.
    for (unsigned attempt = 0; attempt < 200; ++attempt) {
        FILE *f = fopen("ydc-permit.txt", "rb");
        if (f) {
            unsigned serial, allow;
            int fields = fscanf(f, "%u %u", &serial, &allow);
            fclose(f);
            if (fields == 2 && serial == request) {
                if (!allow) return finish("System memory reserve reached");
                return 0;
            }
        }
        Sleep(40);
    }
    return finish("Checkpoint timeout");
}

static void tick(const char *phase) {
    elapsed = (unsigned)(clock_ms() - started);
    if (clock_ms() - lastBeat >= 400) heartbeat(phase);
}

static VkResult allocate(VkMemoryRequirements req, VkMemoryPropertyFlags flags, VkDeviceMemory *out) {
    unsigned type = 0;
    while (type < memory.memoryTypeCount && (!(req.memoryTypeBits & (1u << type)) ||
           (memory.memoryTypes[type].propertyFlags & flags) != flags)) ++type;
    if (type == memory.memoryTypeCount) return VK_ERROR_FEATURE_NOT_PRESENT;
    VkMemoryAllocateInfo ai = {VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO, NULL, req.size, type};
    VkResult rc = vkAllocateMemory(device, &ai, NULL, out);
    if (rc) return rc;
    liveBytes += req.size;
    if (liveBytes > peak) peak = liveBytes;
    return 0;
}

static int makeBuffer(Buffer *b, unsigned bytes, VkBufferUsageFlags usage) {
    VkBufferCreateInfo info = {VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO, NULL, 0, bytes, usage};
    VK(vkCreateBuffer, device, &info, NULL, &b->buffer);
    VkMemoryRequirements req;
    vkGetBufferMemoryRequirements(device, b->buffer, &req);
    VK(allocate, req, VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT, &b->memory);
    VK(vkBindBufferMemory, device, b->buffer, b->memory, 0);
    void *ptr;
    VK(vkMapMemory, device, b->memory, 0, bytes, 0, &ptr);
    b->words = ptr;
    b->bytes = (unsigned)req.size;
    return 0;
}

static void releaseBuffer(Buffer *b) {
    vkUnmapMemory(device, b->memory);
    vkDestroyBuffer(device, b->buffer, NULL);
    vkFreeMemory(device, b->memory, NULL);
    liveBytes -= b->bytes;
}

static int beginCommands(void) {
    VK(vkResetCommandPool, device, commandPool, 0);
    VkCommandBufferBeginInfo info = {VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
    VK(vkBeginCommandBuffer, command, &info);
    return 0;
}

static int submit(VkPipelineStageFlags stageMask, VkAccessFlags writes) {
    VkMemoryBarrier read = {VK_STRUCTURE_TYPE_MEMORY_BARRIER, NULL, writes, VK_ACCESS_HOST_READ_BIT};
    vkCmdPipelineBarrier(command, stageMask, VK_PIPELINE_STAGE_HOST_BIT, 0, 1, &read, 0, NULL, 0, NULL);
    VK(vkEndCommandBuffer, command);
    VkSubmitInfo info = {VK_STRUCTURE_TYPE_SUBMIT_INFO, NULL, 0, NULL, NULL, 1, &command};
    VK(vkQueueSubmit, queue, 1, &info, completed);
    VK(vkWaitForFences, device, 1, &completed, VK_TRUE, 5000000000ULL);
    VK(vkResetFences, device, 1, &completed);
    return 0;
}

// Append graphics to the open command buffer, submit and check the whole frame.
static int drawChecked(unsigned layers, int compute);

static int memoryTest(void) {
    static Buffer retained[64];
    static const unsigned sizes[] = {1, 16, 4, 32, 2, 8, 24, 3};
    const int pressure = mode == PRESSURE || mode == GRAPHICS_PRESSURE;
    const char *phase = pressure ? "pressure" : "churn";
    if (!pressure) TRY(checkpoint(phase, 1));
    started = clock_ms();
    do {
        unsigned n = pressure ? passes : 0;
        unsigned mb = pressure ? 128 : sizes[passes % 8];
        if (pressure) TRY(checkpoint(phase, (n + 1) * 128));
        else step = mb;
        Buffer *b = &retained[n];
        TRY(makeBuffer(b, mb * MIB, VK_BUFFER_USAGE_TRANSFER_DST_BIT));
        allocated = liveBytes;
        TRY(beginCommands());
        vkCmdFillBuffer(command, b->buffer, 0, mb * MIB, SEED + passes);
        if (mode == GRAPHICS_PRESSURE) TRY(drawChecked(1u << (passes % 3), 0));
        else TRY(submit(VK_PIPELINE_STAGE_TRANSFER_BIT, VK_ACCESS_TRANSFER_WRITE_BIT));
        // Revisit retained pages on every increase. Vary the word within each page.
        for (unsigned k = 0; k <= n; ++k) {
            unsigned expected = SEED + (pressure ? k : passes);
            for (unsigned i = passes % 1024; i < mb * MIB / 4; i += 1024) {
                if (((volatile uint32_t *)retained[k].words)[i] != expected) {
                    mismatch = k * (128 * MIB / 4) + i;
                    return finish("Memory mismatch");
                }
            }
        }
        if (!pressure) releaseBuffer(b);
        ++passes;
        ++verified;
        tick(phase);
        if (pressure) TRY(checkpoint("pressure-complete", passes * 128));
    } while (pressure ? passes < option / 128 : elapsed < DURATION);
    if (pressure) {
        heartbeat("release");
        for (unsigned i = 0; i < passes; ++i) releaseBuffer(&retained[i]);
    }
    return 0;
}

typedef struct {
    VkImage image;
    VkImageView view;
    VkDeviceMemory memory;
    unsigned bytes;
} Image;

static VkResult makeImage(Image *im, VkFormat format, VkImageUsageFlags use) {
    VkImageCreateInfo ci = {VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO, NULL, 0, VK_IMAGE_TYPE_2D,
        format, {1024, 1024, 1}, 1, 1, VK_SAMPLE_COUNT_1_BIT, VK_IMAGE_TILING_OPTIMAL, use};
    VkResult rc = vkCreateImage(device, &ci, NULL, &im->image);
    if (rc) return rc;
    VkMemoryRequirements req;
    vkGetImageMemoryRequirements(device, im->image, &req);
    rc = allocate(req, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT, &im->memory);
    if (rc) {
        vkDestroyImage(device, im->image, NULL);
        return rc;
    }
    im->bytes = (unsigned)req.size;
    rc = vkBindImageMemory(device, im->image, im->memory, 0);
    VkImageViewCreateInfo view = {VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO, NULL, 0, im->image,
        VK_IMAGE_VIEW_TYPE_2D, format, {0}, {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1}};
    if (!rc) rc = vkCreateImageView(device, &view, NULL, &im->view);
    if (rc) {
        vkDestroyImage(device, im->image, NULL);
        vkFreeMemory(device, im->memory, NULL);
        liveBytes -= req.size;
        return rc;
    }
    allocated = liveBytes;
    return 0;
}

static void releaseImage(Image im) {
    vkDestroyImageView(device, im.view, NULL);
    vkDestroyImage(device, im.image, NULL);
    vkFreeMemory(device, im.memory, NULL);
    liveBytes -= im.bytes;
}

static VkShaderModule shaderModule(const uint32_t *words, size_t bytes) {
    VkShaderModuleCreateInfo ci = {VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO, NULL, 0, bytes, words};
    VkShaderModule result = VK_NULL_HANDLE;
    code = vkCreateShaderModule(device, &ci, NULL, &result);
    return code ? VK_NULL_HANDLE : result;
}

static const VkBufferImageCopy copyRegion = {0, 0, 0, {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1},
    {0, 0, 0}, {1024, 1024, 1}};

#include "bindings.h"
#include "graphics.h"

static int stress(void) {
    VkCommandPoolCreateInfo pool = {VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO, NULL, 0, family};
    VK(vkCreateCommandPool, device, &pool, NULL, &commandPool);
    VkCommandBufferAllocateInfo alloc = {VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO, NULL,
        commandPool, VK_COMMAND_BUFFER_LEVEL_PRIMARY, 1};
    VK(vkAllocateCommandBuffers, device, &alloc, &command);
    VkFenceCreateInfo fence = {VK_STRUCTURE_TYPE_FENCE_CREATE_INFO};
    VK(vkCreateFence, device, &fence, NULL, &completed);
    if (mode == GRAPHICS || mode == GRAPHICS_PRESSURE || mode == MIXED) TRY(graphicsTest());
    else if (usesTextures() || mode == DESCRIPTORS) TRY(bindingTest());
    else TRY(memoryTest());
    vkDestroyFence(device, completed, NULL);
    vkDestroyCommandPool(device, commandPool, NULL);
    return 0;
}
