#pragma once

// Included inside Resources. All state belongs to one device and is accessed
// under the recorder lock. Only copy Vulkan metadata, never mapped image bytes.
private:
    struct Image {
        Id created, format, width, height, depth, levels, layers, memory, base, allocation = 0;
    };
    struct View {
        Id created, image, generation, format, mip, layer;
    };
    std::unordered_map<Id, Image> images;
    std::unordered_map<Id, View> views;

    void imageInfo(Details &d, Id image, Id expected = 0) const {
        d.handle("image", image);
        auto it = images.find(image);
        if (it == images.end() && !expected && swapImages.count(image)) {
            const auto &s = swapImages.at(image);
            d.handle("swapchain", s.chain);
            d.add("imageIndex", s.index);
            return;
        }
        if (it == images.end() || (expected && it->second.created != expected)) {
            d.add("unknown_image", 1);
            return;
        }
        const auto &im = it->second;
        d.add("image_seq", im.created);
        d.add("format", im.format);
        d.add("width", im.width);
        d.add("height", im.height);
        d.add("depth", im.depth);
        d.add("levels", im.levels);
        d.add("layers", im.layers);
        if (im.memory) {
            d.handle("imageMemory", im.memory);
            d.add("imageMemoryOffset", im.base);
            if (im.allocation) d.add("memory_seq", im.allocation);
        }
    }
    void viewInfo(Details &d, Id view) const {
        d.handle("imageView", view);
        auto it = views.find(view);
        if (it == views.end()) {
            if (view) d.add("unknown_view", 1);
            return;
        }
        const auto &v = it->second;
        d.add("view_seq", v.created);
        d.add("viewFormat", v.format);
        d.add("baseMip", v.mip);
        d.add("baseLayer", v.layer);
        if (v.generation) imageInfo(d, v.image, v.generation);
        else d.handle("image", v.image); // e.g. swapchain image
    }
    static void subresources(Details &d, const VkImageSubresourceRange &s) {
        d.add("aspect", s.aspectMask);
        d.add("firstMip", s.baseMipLevel);
        d.add("levelCount", s.levelCount);
        d.add("firstLayer", s.baseArrayLayer);
        d.add("layerCount", s.layerCount);
    }
    template<class Region>
    void upload(Details &d, VkCommandBuffer cb, VkBuffer src, VkImage dst,
                VkImageLayout layout, uint32_t count, const Region *regions) {
        d.handle("cb", id(cb));
        imageInfo(d, id(dst));
        d.add("dstLayout", layout);
        d.add("regions", count);
        for (uint32_t i = 0; i < count && !d.truncated; ++i) {
            const auto &r = regions[i];
            describe(d, src, r.bufferOffset);
            d.add("rowLength", r.bufferRowLength);
            d.add("imageHeight", r.bufferImageHeight);
            d.add("aspect", r.imageSubresource.aspectMask);
            d.add("mip", r.imageSubresource.mipLevel);
            d.add("firstLayer", r.imageSubresource.baseArrayLayer);
            d.add("layerCount", r.imageSubresource.layerCount);
            d.add("x", r.imageOffset.x);
            d.add("y", r.imageOffset.y);
            d.add("z", r.imageOffset.z);
            d.add("copyWidth", r.imageExtent.width);
            d.add("copyHeight", r.imageExtent.height);
            d.add("copyDepth", r.imageExtent.depth);
        }
    }
    template<class T>
    static void accessMasks(Details &d, const T &b) {
        if constexpr (std::is_same_v<T, VkMemoryBarrier2> ||
                      std::is_same_v<T, VkBufferMemoryBarrier2> ||
                      std::is_same_v<T, VkImageMemoryBarrier2>) {
            d.handle("srcStage", b.srcStageMask);
            d.handle("dstStage", b.dstStageMask);
        }
        d.handle("srcAccess", b.srcAccessMask);
        d.handle("dstAccess", b.dstAccessMask);
    }
    template<class M, class B, class I>
    void barriers(Details &d, VkCommandBuffer cb, VkDependencyFlags flags,
                  uint32_t nm, const M *mem, uint32_t nb, const B *buf, uint32_t ni, const I *img) {
        d.handle("cb", id(cb));
        d.add("dependencyFlags", flags);
        d.add("memoryBarriers", nm);
        d.add("bufferBarriers", nb);
        d.add("imageBarriers", ni);
        for (uint32_t i = 0; i < nm && !d.truncated; ++i) accessMasks(d, mem[i]);
        for (uint32_t i = 0; i < nb && !d.truncated; ++i) {
            const auto &b = buf[i];
            describe(d, b.buffer, b.offset, b.size);
            d.add("range", b.size);
            d.add("srcFamily", b.srcQueueFamilyIndex);
            d.add("dstFamily", b.dstQueueFamilyIndex);
            accessMasks(d, b);
        }
        for (uint32_t i = 0; i < ni && !d.truncated; ++i) {
            const auto &b = img[i];
            imageInfo(d, id(b.image));
            d.add("oldLayout", b.oldLayout);
            d.add("newLayout", b.newLayout);
            d.add("srcFamily", b.srcQueueFamilyIndex);
            d.add("dstFamily", b.dstQueueFamilyIndex);
            subresources(d, b.subresourceRange);
            accessMasks(d, b);
        }
    }
public:
    void track(Details &d, VkResult r, Id seq, VkDevice, const VkImageCreateInfo *info,
               const VkAllocationCallbacks *, VkImage *out) {
        d.add("usage", info->usage);
        d.add("initialLayout", info->initialLayout);
        if (r != VK_SUCCESS) {
            d.add("format", info->format);
            d.add("width", info->extent.width);
            d.add("height", info->extent.height);
            return;
        }
        room(images, 65536, d);
        images[id(*out)] = {seq, Id(info->format), info->extent.width, info->extent.height,
                            info->extent.depth, info->mipLevels, info->arrayLayers, 0, 0};
        imageInfo(d, id(*out));
    }
    void track(Details &d, VkResult, Id seq, VkDevice, VkImage image, const VkAllocationCallbacks *) {
        if (images.count(id(image))) retire(images.at(id(image)).created, seq);
        imageInfo(d, id(image));
        images.erase(id(image));
    }
    void track(Details &d, VkResult r, Id, VkDevice, VkImage image, VkDeviceMemory memory, VkDeviceSize offset) {
        auto it = images.find(id(image));
        if (r == VK_SUCCESS && it != images.end()) {
            it->second.memory = id(memory);
            it->second.allocation = generation(id(memory));
            it->second.base = offset;
        }
        imageInfo(d, id(image));
    }
    void track(Details &d, VkResult r, Id seq, VkDevice dev, uint32_t n, const VkBindImageMemoryInfo *infos) {
        for (uint32_t i = 0; i < n; ++i) {
            const auto &b = infos[i];
            // Disjoint planes do not have one binding for the whole image.
            auto p = static_cast<const VkBaseInStructure *>(b.pNext);
            while (p && p->sType != VK_STRUCTURE_TYPE_BIND_IMAGE_PLANE_MEMORY_INFO) p = p->pNext;
            if (p) {
                d.handle("image", id(b.image));
                d.add("plane", reinterpret_cast<const VkBindImagePlaneMemoryInfo *>(p)->planeAspect);
                d.handle("planeMemory", id(b.memory));
                d.add("planeOffset", b.memoryOffset);
            } else track(d, r, seq, dev, b.image, b.memory, b.memoryOffset);
        }
    }
    void track(Details &d, VkResult r, Id seq, VkDevice, const VkImageViewCreateInfo *info,
               const VkAllocationCallbacks *, VkImageView *out) {
        subresources(d, info->subresourceRange);
        Id image = id(info->image);
        if (r != VK_SUCCESS) { imageInfo(d, image); return; }
        auto it = images.find(image);
        room(views, 65536, d);
        views[id(*out)] = {seq, image, it == images.end() ? 0 : it->second.created, Id(info->format),
                           info->subresourceRange.baseMipLevel, info->subresourceRange.baseArrayLayer};
        viewInfo(d, id(*out));
    }
    void track(Details &d, VkResult, Id seq, VkDevice, VkImageView view, const VkAllocationCallbacks *) {
        if (views.count(id(view))) retire(views.at(id(view)).created, seq);
        viewInfo(d, id(view));
        views.erase(id(view));
    }
    void track(Details &d, VkResult, Id, VkCommandBuffer cb, VkBuffer src, VkImage dst,
               VkImageLayout layout, uint32_t n, const VkBufferImageCopy *regions) {
        upload(d, cb, src, dst, layout, n, regions);
    }
    void track(Details &d, VkResult, Id, VkCommandBuffer cb, const VkCopyBufferToImageInfo2 *info) {
        upload(d, cb, info->srcBuffer, info->dstImage, info->dstImageLayout, info->regionCount, info->pRegions);
    }
    void track(Details &d, VkResult, Id, VkCommandBuffer cb, VkPipelineStageFlags src, VkPipelineStageFlags dst,
               VkDependencyFlags flags, uint32_t nm, const VkMemoryBarrier *mem,
               uint32_t nb, const VkBufferMemoryBarrier *buf, uint32_t ni, const VkImageMemoryBarrier *img) {
        d.handle("srcStage", src);
        d.handle("dstStage", dst);
        barriers(d, cb, flags, nm, mem, nb, buf, ni, img);
    }
    void track(Details &d, VkResult, Id, VkCommandBuffer cb, const VkDependencyInfo *dep) {
        barriers(d, cb, dep->dependencyFlags, dep->memoryBarrierCount, dep->pMemoryBarriers,
                 dep->bufferMemoryBarrierCount, dep->pBufferMemoryBarriers,
                 dep->imageMemoryBarrierCount, dep->pImageMemoryBarriers);
    }
