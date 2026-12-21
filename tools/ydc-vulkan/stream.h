// The image ID is repeated across every row. Both endpoints in a BC7 mode 6
// block are identical, including their p-bits, so indices may all be zero.
static void encodeBlocks(uint32_t *words, unsigned id) {
    for (unsigned b = 0; b < 256 * 256; ++b) {
        unsigned white = (id >> (b & 31)) & 1;
        words[4*b] = white ? 0xffffffc0u : 0x40u;
        words[4*b+1] = white ? UINT32_MAX : 0;
        words[4*b+2] = white;
        words[4*b+3] = 0;
    }
}

#define RESIDENT_IMAGES 512
#define STREAM_RING 8
static int streamLoop(VkDescriptorPool pool, VkPipeline pipeline, VkPipelineLayout layout, Buffer out) {
    static Image images[RESIDENT_IMAGES];
    static unsigned ids[RESIDENT_IMAGES];
    const int retain = mode == TEXTURE_MEMORY;
    const unsigned capacity = retain ? RESIDENT_IMAGES : STREAM_RING;
    const char *phase = retain ? "texture-memory" : mode == MIXED ? "mixed" : "streaming";
    BCResult *r = &results[6];
    if (bc[6] == '-') {
        r->status = "unsupported";
        return finish("BC7 unavailable");
    }
    Buffer upload, working;
    TRY(makeBuffer(&upload, MIB, VK_BUFFER_USAGE_TRANSFER_SRC_BIT));
    VkSamplerCreateInfo sci = {VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO};
    VkSampler sampler;
    VK(vkCreateSampler, device, &sci, NULL, &sampler);
    VkDescriptorSetAllocateInfo alloc = {VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO, NULL, pool, 1, layouts};
    started = clock_ms();
    if (mode == MIXED) {
        TRY(checkpoint("mixed-buffer", 128));
        TRY(makeBuffer(&working, 128*MIB, VK_BUFFER_USAGE_TRANSFER_DST_BIT));
    }
    do {
        if (uploads % 16 == 0) TRY(checkpoint(phase, uploads + 1));
        unsigned slot = uploads % capacity;
        // Every submission has completed before its descriptor or image is recycled.
        VK(vkResetDescriptorPool, device, pool, 0);
        VK(vkAllocateDescriptorSets, device, &alloc, sets);
        if (uploads >= capacity) releaseImage(images[slot]);
        VK(makeImage, &images[slot], formats[6], VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_SAMPLED_BIT);
        ids[slot] = ++uploads;
        encodeBlocks(upload.words, uploads);
        // Check the fresh upload and periodically sample an older allocation without rewriting it.
        unsigned checks = uploads % STREAM_RING == 0 ? 2 : 1;
        for (unsigned j = 0; j < checks; ++j) {
            unsigned index = !j ? slot : retain ? (uploads / STREAM_RING - 1) : (slot + 1) % capacity;
            TRY(sampleImage(pipeline, layout, out, upload, sampler, images[index], ids[index] + 8, !j,
                            mode == MIXED && !j ? &working : NULL));
            ++passes;
            if (!checkPixels(r, out.words, passes)) return finish("BC7 verification failed");
            ++verified;
            revisits += j;
        }
        if (mode == MIXED) {
            for (unsigned i = uploads % 1024; i < 128*MIB/4; i += 1024) {
                if (((volatile uint32_t *)working.words)[i] != SEED + uploads) {
                    mismatch = i;
                    return finish("Mixed buffer mismatch");
                }
            }
        }
        tick(phase);
    } while (retain ? uploads < capacity : elapsed < DURATION || uploads <= capacity);
    r->status = "passed";
    tested = 64;
    TRY(checkpoint("stream-complete", uploads));
    for (unsigned i = 0; i < capacity; ++i) releaseImage(images[i]);
    if (mode == MIXED) releaseBuffer(&working);
    vkDestroySampler(device, sampler, NULL);
    releaseBuffer(&upload);
    return 0;
}
