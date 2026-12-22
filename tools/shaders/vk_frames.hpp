#pragma once

// Included inside Resources. Track WSI generations across the 512-call window.
// An observed semaphore signal is a correlation hint, not proof of completion.
private:
    struct SwapImage { Id chain, index; };
    struct Frame {
        Id seq, chain, index, sem, fence, queue, acquire, signal;
        VkResult result;
        bool present;
        bool destroyed = false;
    };
    struct Pipeline {
        Id seq, fingerprint;
        bool complete;
    };
    std::unordered_map<Id, SwapImage> swapImages;
    std::deque<Frame> frames;
    std::unordered_map<Id, Id> shaders;
    std::unordered_map<Id, Pipeline> pipelines;
    static Id mix(Id hash, Id word) {
        return (hash ^ word) * 1099511628211ULL;
    }
    static Id shaderId(const VkShaderModuleCreateInfo &info) {
        Id hash = 14695981039346656037ULL;
        for (size_t i = 0; i < info.codeSize / sizeof(uint32_t); ++i)
            hash = mix(hash, info.pCode[i]);
        return hash;
    }
    void pipelineInfo(Details &d, Id pipeline) const {
        d.handle("pipeline", pipeline);
        auto it = pipelines.find(pipeline);
        if (it == pipelines.end()) return;
        d.add("pipeline_seq", it->second.seq);
        if (it->second.complete) d.handle("shaderStages", it->second.fingerprint);
        else d.add("unknown_stages", 1);
    }
    void registerPipeline(Details &d, Id seq, VkPipeline pipeline, uint32_t n,
                          const VkPipelineShaderStageCreateInfo *stages) {
        if (!pipeline) return;
        Pipeline p{seq, 14695981039346656037ULL, n != 0};
        for (uint32_t j = 0; j < n; ++j) {
            const auto &stage = stages[j];
            auto module = shaders.find(id(stage.module));
            Id code = 0;
            if (module != shaders.end()) code = module->second;
            else if (auto info = extension(stage.pNext, VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO))
                code = shaderId(*reinterpret_cast<const VkShaderModuleCreateInfo *>(info));
            else p.complete = false;
            p.fingerprint = mix(mix(p.fingerprint, stage.stage), code);
            if (stage.pName)
                for (const char *name = stage.pName; *name; ++name)
                    p.fingerprint = mix(p.fingerprint, static_cast<unsigned char>(*name));
        }
        room(pipelines, 65536, d);
        pipelines[id(pipeline)] = p;
        pipelineInfo(d, id(pipeline));
    }
    void frame(Frame f) {
        frames.push_back(f);
        if (frames.size() > 64) frames.pop_front();
    }
    void acquired(Details &d, VkResult r, Id seq, VkSwapchainKHR chain,
                  uint64_t timeout, VkSemaphore sem, VkFence fence, const uint32_t *index) {
        d.handle("swapchain", id(chain));
        d.add("timeout_ns", timeout);
        d.handle("acquireSignal", id(sem));
        d.handle("fence", id(fence));
        if (r != VK_SUCCESS && r != VK_SUBOPTIMAL_KHR) return;
        if (fence) fences.erase(id(fence));
        d.add("imageIndex", *index);
        frame({seq, id(chain), *index, id(sem), id(fence), 0, 0, 0, r, false});
    }
    Id lastSignal(Id sem) const {
        if (!sem) return 0;
        for (auto it = recent.rbegin(); it != recent.rend(); ++it) {
            if (it->result != VK_SUCCESS) continue;
            for (const auto &field : it->summary.fields)
                if (field.value == sem && !strcmp(field.name, "signal")) return it->batch->seq;
        }
        return 0;
    }
    void printFrames(FILE *out) const {
        for (const auto &f : frames)
            fprintf(out, "WSI op=%s call_seq=%llu swapchain=0x%llx imageIndex=%llu semaphore=0x%llx fence=0x%llx queue=0x%llx acquire_seq=%llu signal_submit=%llu VkResult=%d\n",
                    f.present ? "present" : "acquire", f.seq, f.chain, f.index, f.sem, f.fence, f.queue,
                    f.acquire, f.signal, int(f.result));
    }
public:
    void track(Details &d, VkResult r, Id, VkDevice, const VkShaderModuleCreateInfo *info,
               const VkAllocationCallbacks *, VkShaderModule *out) {
        if (r != VK_SUCCESS) return;
        room(shaders, 65536, d);
        Id value = shaderId(*info);
        shaders[id(*out)] = value;
        d.handle("shader", id(*out));
        d.handle("codeId", value);
    }
    void track(Details &d, VkResult, Id, VkDevice, VkShaderModule module, const VkAllocationCallbacks *) {
        d.handle("shader", id(module));
        shaders.erase(id(module));
    }
    void track(Details &d, VkResult r, Id seq, VkDevice, VkPipelineCache, uint32_t n,
               const VkGraphicsPipelineCreateInfo *info, const VkAllocationCallbacks *, VkPipeline *out) {
        if (r != VK_SUCCESS) return;
        for (uint32_t i = 0; i < n; ++i)
            registerPipeline(d, seq, out[i], info[i].stageCount, info[i].pStages);
    }
    void track(Details &d, VkResult r, Id seq, VkDevice, VkPipelineCache, uint32_t n,
               const VkComputePipelineCreateInfo *info, const VkAllocationCallbacks *, VkPipeline *out) {
        if (r != VK_SUCCESS) return;
        for (uint32_t i = 0; i < n; ++i) registerPipeline(d, seq, out[i], 1, &info[i].stage);
    }
    void track(Details &d, VkResult, Id, VkDevice, VkPipeline pipeline, const VkAllocationCallbacks *) {
        pipelineInfo(d, id(pipeline));
        pipelines.erase(id(pipeline));
    }
    void track(Details &d, VkResult r, Id, VkDevice, const VkSwapchainCreateInfoKHR *ci,
               const VkAllocationCallbacks *, VkSwapchainKHR *out) {
        if (r == VK_SUCCESS) d.handle("swapchain", id(*out));
        d.add("width", ci->imageExtent.width);
        d.add("height", ci->imageExtent.height);
        d.add("format", ci->imageFormat);
        d.add("presentMode", ci->presentMode);
    }
    void track(Details &d, VkResult r, Id, VkDevice, VkSwapchainKHR chain, uint32_t *n, VkImage *out) {
        d.handle("swapchain", id(chain));
        if (r != VK_SUCCESS && r != VK_INCOMPLETE) return;
        d.add("imageCount", *n);
        if (out) for (uint32_t i = 0; i < *n; ++i) {
            room(swapImages, 4096, d);
            swapImages[id(out[i])] = {id(chain), i};
            d.handle("image", id(out[i]));
        }
    }
    void track(Details &d, VkResult, Id, VkDevice, VkSwapchainKHR chain, const VkAllocationCallbacks *) {
        d.handle("swapchain", id(chain));
        for (auto it = swapImages.begin(); it != swapImages.end();)
            if (it->second.chain == id(chain)) it = swapImages.erase(it);
            else ++it;
        for (auto &f : frames) if (f.chain == id(chain) && !f.present) f.destroyed = true;
    }
    void track(Details &d, VkResult r, Id seq, VkDevice, VkSwapchainKHR chain, uint64_t timeout,
               VkSemaphore sem, VkFence fence, uint32_t *index) {
        acquired(d, r, seq, chain, timeout, sem, fence, index);
    }
    void track(Details &d, VkResult r, Id seq, VkDevice, const VkAcquireNextImageInfoKHR *info, uint32_t *index) {
        acquired(d, r, seq, info->swapchain, info->timeout, info->semaphore, info->fence, index);
    }
    void track(Details &d, VkResult r, Id seq, VkQueue queue, const VkPresentInfoKHR *info) {
        d.handle("queue", id(queue));
        for (uint32_t i = 0; i < info->waitSemaphoreCount && !d.truncated; ++i) {
            Id sem = id(info->pWaitSemaphores[i]);
            d.handle("presentWait", sem);
            d.add("signal_submit", lastSignal(sem));
        }
        if (!info->pSwapchains || !info->pImageIndices) return;
        for (uint32_t i = 0; i < info->swapchainCount; ++i) {
            Id chain = id(info->pSwapchains[i]), index = info->pImageIndices[i], acquire = 0;
            for (auto it = frames.rbegin(); it != frames.rend(); ++it)
                if (it->chain == chain && it->index == index) {
                    if (!it->present && !it->destroyed) acquire = it->seq;
                    break;
                }
            d.handle("swapchain", chain);
            d.add("imageIndex", index);
            d.add("acquire_seq", acquire);
            Id sem = info->waitSemaphoreCount == 1 ? id(info->pWaitSemaphores[0]) : 0;
            frame({seq, chain, index, sem, 0, id(queue), acquire, lastSignal(sem),
                   info->pResults ? info->pResults[i] : r, true});
        }
    }
