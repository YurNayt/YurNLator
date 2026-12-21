static const uint32_t sampleShader[] = {
#include "sample.comp.inc"
};

#define SETS 1024
static VkDescriptorSet sets[SETS];
static VkDescriptorSetLayout layouts[SETS];

static int descriptorLoop(VkDescriptorPool pool, VkPipeline pipeline, VkPipelineLayout layout, Buffer out) {
    VkDescriptorSetAllocateInfo alloc = {VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO, NULL, pool, SETS, layouts};
    started = clock_ms();
    do {
        // Reset only after the previous submission's fence has signaled.
        VK(vkResetDescriptorPool, device, pool, 0);
        VK(vkAllocateDescriptorSets, device, &alloc, sets);
        TRY(beginCommands());
        vkCmdFillBuffer(command, out.buffer, 0, 4*MIB, SEED + passes);
        VkMemoryBarrier read = {VK_STRUCTURE_TYPE_MEMORY_BARRIER, NULL, VK_ACCESS_TRANSFER_WRITE_BIT,
            VK_ACCESS_SHADER_READ_BIT | VK_ACCESS_SHADER_WRITE_BIT};
        vkCmdPipelineBarrier(command, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
            0, 1, &read, 0, NULL, 0, NULL);
        vkCmdBindPipeline(command, VK_PIPELINE_BIND_POINT_COMPUTE, pipeline);
        for (unsigned i = 0; i < SETS; ++i) {
            VkDescriptorBufferInfo range = {out.buffer, i * 4096, 4096};
            VkWriteDescriptorSet write = {VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET, NULL, sets[i], 0, 0, 1,
                VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, NULL, &range};
            vkUpdateDescriptorSets(device, 1, &write, 0, NULL);
            vkCmdBindDescriptorSets(command, VK_PIPELINE_BIND_POINT_COMPUTE, layout, 0, 1, &sets[i], 0, NULL);
            vkCmdDispatch(command, 16, 1, 1);
        }
        TRY(submit(VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, VK_ACCESS_SHADER_WRITE_BIT));
        uint32_t x = (SEED + passes) ^ (passes % 1024);
        for (unsigned j = 0; j < 32; ++j) x = (x ^ (x >> 16)) * 0x7feb352du + j;
        for (unsigned i = 0; i < SETS; ++i) {
            unsigned word = i * 1024 + passes % 1024;
            if (out.words[word] != x) { mismatch = word; return finish("Descriptor mismatch"); }
        }
        verified += SETS;
        ++passes;
        tick("descriptors");
    } while (elapsed < DURATION || passes < 2);
    return 0;
}

#define TEX_BYTES (4*MIB + 9*sizeof(uint32_t))

static int sampleImage(VkPipeline pipeline, VkPipelineLayout layout, Buffer out, Buffer upload,
                       VkSampler sampler, Image im, unsigned f, int copy, Buffer *mixed) {
    VkDescriptorImageInfo image = {sampler, im.view, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL};
    VkDescriptorBufferInfo target = {out.buffer, 0, TEX_BYTES};
    VkWriteDescriptorSet writes[] = {
        {VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET, NULL, sets[0], 0, 0, 1,
            VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, &image},
        {VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET, NULL, sets[0], 1, 0, 1,
            VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, NULL, &target}
    };
    vkUpdateDescriptorSets(device, 2, writes, 0, NULL);
    TRY(beginCommands());
    if (mixed) vkCmdFillBuffer(command, mixed->buffer, 0, 128*MIB, SEED + uploads);
    if (copy) {
        VkImageMemoryBarrier barrier = {VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER, NULL, 0,
            VK_ACCESS_TRANSFER_WRITE_BIT, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
            VK_QUEUE_FAMILY_IGNORED, VK_QUEUE_FAMILY_IGNORED, im.image,
            {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1}};
        vkCmdPipelineBarrier(command, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT,
            0, 0, NULL, 0, NULL, 1, &barrier);
        vkCmdCopyBufferToImage(command, upload.buffer, im.image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &copyRegion);
        barrier.srcAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
        barrier.dstAccessMask = VK_ACCESS_SHADER_READ_BIT;
        barrier.oldLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
        barrier.newLayout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
        vkCmdPipelineBarrier(command, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
            0, 0, NULL, 0, NULL, 1, &barrier);
    }
    vkCmdBindPipeline(command, VK_PIPELINE_BIND_POINT_COMPUTE, pipeline);
    vkCmdBindDescriptorSets(command, VK_PIPELINE_BIND_POINT_COMPUTE, layout, 0, 1, sets, 0, NULL);
    out.words[MIB] = 0;
    unsigned params[] = {f, passes + 1};
    vkCmdPushConstants(command, layout, VK_SHADER_STAGE_COMPUTE_BIT, 0, 8, params);
    vkCmdDispatch(command, 128, 128, 1);
    if (mixed) return drawChecked(1u << (uploads % 3), 1);
    return submit(VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, VK_ACCESS_SHADER_WRITE_BIT);
}

#include "stream.h"

static int textureLoop(VkDescriptorPool pool, VkPipeline pipeline, VkPipelineLayout layout, Buffer out) {
    Buffer upload;
    TRY(makeBuffer(&upload, MIB, VK_BUFFER_USAGE_TRANSFER_SRC_BIT));
    VkSamplerCreateInfo sci = {VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO};
    VkSampler sampler;
    VK(vkCreateSampler, device, &sci, NULL, &sampler);
    VkDescriptorSetAllocateInfo alloc = {VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO, NULL, pool, 1, layouts};
    VK(vkAllocateDescriptorSets, device, &alloc, sets);
    started = clock_ms();
    for (unsigned f = 1; f <= 7; ++f) {
        if (option && option != f) continue;
        BCResult *r = &results[f-1];
        TRY(checkpoint("texture", f));
        Image im;
        VkImageUsageFlags use = VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_SAMPLED_BIT;
        VkImageFormatProperties caps;
        VkResult rc = vkGetPhysicalDeviceImageFormatProperties(gpu, formats[f-1], VK_IMAGE_TYPE_2D,
            VK_IMAGE_TILING_OPTIMAL, use, 0, &caps);
        if (!rc && (bc[f-1] == '-' || caps.maxExtent.width < 1024 || caps.maxExtent.height < 1024))
            rc = VK_ERROR_FORMAT_NOT_SUPPORTED;
        if (!rc) rc = makeImage(&im, formats[f-1], use);
        if (rc) {
            r->vk = rc;
            r->status = rc == VK_ERROR_FORMAT_NOT_SUPPORTED ? "unsupported" : "api_error";
            if (rc == VK_ERROR_DEVICE_LOST) {
                code = rc;
                return finish("VK_ERROR_DEVICE_LOST");
            }
            TRY(checkpoint("texture-complete", f));
            continue;
        }
        unsigned words = f == 1 || f == 4 ? 2 : 4;
        for (unsigned b = 0; b < 256*256; ++b) {
            uint32_t *p = upload.words + b * words;
            for (unsigned j = 0; j < words; ++j) p[j] = 0;
            if (f == 7) p[0] = 0x40; // Mode 6 with zero endpoints and indices.
            else if (!(b & 1) && f <= 5) {
                if (f <= 3) p[f == 1 ? 0 : 2] = 0xffff;
                else p[0] = 255;
            }
        }
        uint64_t begin = clock_ms();
        do {
            TRY(sampleImage(pipeline, layout, out, upload, sampler, im, f, 1, NULL));
            int ok = checkPixels(r, out.words, passes + 1);
            ++passes;
            if (ok) ++verified;
            tick("texture");
            if (!ok) break;
        } while (clock_ms() - begin < (option ? DURATION : DURATION / 7));
        if (!r->status) {
            r->status = "passed";
            tested |= 1u << (f-1);
        }
        TRY(checkpoint("texture-complete", f));
        releaseImage(im);
    }
    vkDestroySampler(device, sampler, NULL);
    releaseBuffer(&upload);
    return 0;
}

static int bindingTest(void) {
    int texture = usesTextures();
    TRY(checkpoint(texture ? "texture-setup" : "descriptors", texture ? 0 : SETS));
    Buffer out;
    TRY(makeBuffer(&out, texture ? TEX_BYTES : 4*MIB, VK_BUFFER_USAGE_STORAGE_BUFFER_BIT | VK_BUFFER_USAGE_TRANSFER_DST_BIT));
    allocated = liveBytes;
    VkDescriptorSetLayoutBinding bindings[] = {
        {0, VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 1, VK_SHADER_STAGE_COMPUTE_BIT},
        {0, VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 1, VK_SHADER_STAGE_COMPUTE_BIT}
    };
    if (texture) bindings[0].binding = 1;
    VkDescriptorSetLayoutCreateInfo li = {VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO, NULL, 0,
        texture ? 2u : 1u, bindings};
    VK(vkCreateDescriptorSetLayout, device, &li, NULL, &layouts[0]);
    for (unsigned i = 1; i < SETS; ++i) layouts[i] = layouts[0];
    VkPushConstantRange range = {VK_SHADER_STAGE_COMPUTE_BIT, 0, 8};
    VkPipelineLayoutCreateInfo pi = {VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO, NULL, 0, 1, layouts,
        texture ? 1u : 0u, &range};
    VkPipelineLayout layout;
    VK(vkCreatePipelineLayout, device, &pi, NULL, &layout);
    VkShaderModule module = texture ? shaderModule(sampleShader, sizeof(sampleShader)) : shaderModule(shader, sizeof(shader));
    if (!module) return finish("vkCreateShaderModule");
    VkComputePipelineCreateInfo pc = {VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO, NULL, 0,
        {VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO, NULL, 0, VK_SHADER_STAGE_COMPUTE_BIT, module, "main"}, layout};
    VkPipeline pipeline;
    VK(vkCreateComputePipelines, device, VK_NULL_HANDLE, 1, &pc, NULL, &pipeline);
    VkDescriptorPoolSize sizes[] = {{VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, SETS}, {VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 1}};
    VkDescriptorPoolCreateInfo poolInfo = {VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO, NULL, 0, SETS,
        texture ? 2u : 1u, sizes};
    VkDescriptorPool pool;
    VK(vkCreateDescriptorPool, device, &poolInfo, NULL, &pool);
    if (texture && mode != TEXTURE) TRY(streamLoop(pool, pipeline, layout, out));
    else if (texture) TRY(textureLoop(pool, pipeline, layout, out));
    else TRY(descriptorLoop(pool, pipeline, layout, out));
    vkDestroyDescriptorPool(device, pool, NULL);
    vkDestroyPipeline(device, pipeline, NULL);
    vkDestroyShaderModule(device, module, NULL);
    vkDestroyPipelineLayout(device, layout, NULL);
    vkDestroyDescriptorSetLayout(device, layouts[0], NULL);
    releaseBuffer(&out);
    return 0;
}
