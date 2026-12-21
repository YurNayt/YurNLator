static const uint32_t vertexCode[] = {
#include "tiles.vert.inc"
};
static const uint32_t fragmentCode[] = {
#include "tiles.frag.inc"
};

// Valid only during graphicsTest, while the render pass and clear value are alive.
static struct {
    VkRenderPassBeginInfo begin;
    VkPipeline pipeline;
    VkPipelineLayout layout;
    VkImage image;
    Buffer pixels;
} renderState;

static int drawChecked(unsigned layers, int compute) {
    vkCmdBeginRenderPass(command, &renderState.begin, VK_SUBPASS_CONTENTS_INLINE);
    vkCmdBindPipeline(command, VK_PIPELINE_BIND_POINT_GRAPHICS, renderState.pipeline);
    unsigned parity = frames & 1;
    vkCmdPushConstants(command, renderState.layout, VK_SHADER_STAGE_FRAGMENT_BIT, 0, 4, &parity);
    vkCmdDraw(command, 6, 65536 * layers, 0, 0);
    vkCmdEndRenderPass(command);
    vkCmdCopyImageToBuffer(command, renderState.image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, renderState.pixels.buffer, 1, &copyRegion);
    VkPipelineStageFlags stages = VK_PIPELINE_STAGE_TRANSFER_BIT;
    VkAccessFlags writes = VK_ACCESS_TRANSFER_WRITE_BIT;
    if (compute) {
        stages |= VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT;
        writes |= VK_ACCESS_SHADER_WRITE_BIT;
    }
    TRY(submit(stages, writes));
    for (unsigned i = 0; i < MIB; ++i) {
        if (renderState.pixels.words[i] != (parity ? 0xffffffffu : 0xffff00ffu)) { mismatch = i; return finish("Render mismatch"); }
    }
    ++frames;
    return 0;
}

static int graphicsTest(void) {
    TRY(checkpoint("graphics-setup", 0));
    Buffer pixels;
    TRY(makeBuffer(&pixels, 4*MIB, VK_BUFFER_USAGE_TRANSFER_DST_BIT));
    Image im;
    VK(makeImage, &im, VK_FORMAT_R8G8B8A8_UNORM, VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT);
    VkAttachmentDescription attachment = {0, VK_FORMAT_R8G8B8A8_UNORM, VK_SAMPLE_COUNT_1_BIT,
        VK_ATTACHMENT_LOAD_OP_CLEAR, VK_ATTACHMENT_STORE_OP_STORE, VK_ATTACHMENT_LOAD_OP_DONT_CARE,
        VK_ATTACHMENT_STORE_OP_DONT_CARE, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL};
    VkAttachmentReference ref = {0, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL};
    VkSubpassDescription sub = {0, VK_PIPELINE_BIND_POINT_GRAPHICS, 0, NULL, 1, &ref};
    VkSubpassDependency dep = {0, VK_SUBPASS_EXTERNAL, VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT,
        VK_PIPELINE_STAGE_TRANSFER_BIT, VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT, VK_ACCESS_TRANSFER_READ_BIT};
    VkRenderPassCreateInfo ri = {VK_STRUCTURE_TYPE_RENDER_PASS_CREATE_INFO, NULL, 0, 1, &attachment, 1, &sub, 1, &dep};
    VkRenderPass render;
    VK(vkCreateRenderPass, device, &ri, NULL, &render);
    VkFramebufferCreateInfo fi = {VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO, NULL, 0, render, 1, &im.view, 1024, 1024, 1};
    VkFramebuffer framebuffer;
    VK(vkCreateFramebuffer, device, &fi, NULL, &framebuffer);
    VkPushConstantRange range = {VK_SHADER_STAGE_FRAGMENT_BIT, 0, 4};
    VkPipelineLayoutCreateInfo li = {VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO, NULL, 0, 0, NULL, 1, &range};
    VkPipelineLayout layout;
    VK(vkCreatePipelineLayout, device, &li, NULL, &layout);
    VkShaderModule vs = shaderModule(vertexCode, sizeof(vertexCode));
    if (!vs) return finish("Vertex shader");
    VkShaderModule fs = shaderModule(fragmentCode, sizeof(fragmentCode));
    if (!fs) return finish("Fragment shader");
    VkPipelineShaderStageCreateInfo stages[] = {
        {VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO, NULL, 0, VK_SHADER_STAGE_VERTEX_BIT, vs, "main"},
        {VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO, NULL, 0, VK_SHADER_STAGE_FRAGMENT_BIT, fs, "main"}
    };
    VkPipelineVertexInputStateCreateInfo vi = {VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO};
    VkPipelineInputAssemblyStateCreateInfo ia = {VK_STRUCTURE_TYPE_PIPELINE_INPUT_ASSEMBLY_STATE_CREATE_INFO,
        NULL, 0, VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST};
    VkViewport viewport = {0, 0, 1024, 1024, 0, 1};
    VkRect2D rect = {{0, 0}, {1024, 1024}};
    VkPipelineViewportStateCreateInfo vp = {VK_STRUCTURE_TYPE_PIPELINE_VIEWPORT_STATE_CREATE_INFO,
        NULL, 0, 1, &viewport, 1, &rect};
    VkPipelineRasterizationStateCreateInfo rs = {VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_STATE_CREATE_INFO};
    rs.lineWidth = 1;
    VkPipelineMultisampleStateCreateInfo ms = {VK_STRUCTURE_TYPE_PIPELINE_MULTISAMPLE_STATE_CREATE_INFO,
        NULL, 0, VK_SAMPLE_COUNT_1_BIT};
    VkPipelineColorBlendAttachmentState color = {0};
    color.colorWriteMask = 15;
    VkPipelineColorBlendStateCreateInfo blend = {VK_STRUCTURE_TYPE_PIPELINE_COLOR_BLEND_STATE_CREATE_INFO,
        NULL, 0, VK_FALSE, VK_LOGIC_OP_COPY, 1, &color};
    VkGraphicsPipelineCreateInfo pc = {VK_STRUCTURE_TYPE_GRAPHICS_PIPELINE_CREATE_INFO, NULL, 0,
        2, stages, &vi, &ia, NULL, &vp, &rs, &ms, NULL, &blend, NULL, layout, render};
    VkPipeline pipeline;
    VK(vkCreateGraphicsPipelines, device, VK_NULL_HANDLE, 1, &pc, NULL, &pipeline);
    VkClearValue clear = {0};
    VkRenderPassBeginInfo bi = {VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO, NULL, render, framebuffer, rect, 1, &clear};
    renderState.begin = bi;
    renderState.pipeline = pipeline;
    renderState.layout = layout;
    renderState.image = im.image;
    renderState.pixels = pixels;
    if (mode == GRAPHICS_PRESSURE) {
        TRY(memoryTest());
    } else if (mode == MIXED) {
        TRY(bindingTest());
    } else {
        started = clock_ms();
        for (unsigned layers = 1; layers <= 4; layers *= 2) {
            TRY(checkpoint("graphics", 131072 * layers));
            uint64_t begin = clock_ms();
            do {
                TRY(beginCommands());
                TRY(drawChecked(layers, 0));
                ++passes;
                ++verified;
                tick("graphics");
            } while (clock_ms() - begin < DURATION / 3);
            tested |= layers;
            TRY(checkpoint("graphics-complete", 131072 * layers));
        }
    }
    vkDestroyPipeline(device, pipeline, NULL);
    vkDestroyShaderModule(device, vs, NULL);
    vkDestroyShaderModule(device, fs, NULL);
    vkDestroyPipelineLayout(device, layout, NULL);
    vkDestroyFramebuffer(device, framebuffer, NULL);
    vkDestroyRenderPass(device, render, NULL);
    releaseImage(im);
    releaseBuffer(&pixels);
    return 0;
}
