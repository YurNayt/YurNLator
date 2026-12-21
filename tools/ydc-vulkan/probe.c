// Direct Vulkan 1.0 diagnostics without presentation, DXGI or Direct3D.
#define VK_NO_PROTOTYPES
#include <vulkan/vulkan_core.h>
#ifdef _WIN32
int _fltused = 0;
typedef void FILE;
__declspec(dllimport) int fscanf(FILE *, const char *, ...);
__declspec(dllimport) void Sleep(unsigned);
__declspec(dllimport) FILE *fopen(const char *, const char *);
__declspec(dllimport) int fprintf(FILE *, const char *, ...);
__declspec(dllimport) int fclose(FILE *);
__declspec(dllimport) int strcmp(const char *, const char *);
__declspec(dllimport) void ExitProcess(unsigned);
__declspec(dllimport) unsigned GetModuleFileNameA(void *, char *, unsigned);
__declspec(dllimport) int SetCurrentDirectoryA(const char *);
__declspec(dllimport) uint64_t GetTickCount64(void);
__declspec(dllimport) int MoveFileExA(const char *, const char *, unsigned);
__declspec(dllimport) void *LoadLibraryA(const char *);
__declspec(dllimport) void *GetProcAddress(void *, const char *);
#define clock_ms GetTickCount64
#define publish(a,b) MoveFileExA(a,b,1)
#define DURATION 30000
#else
#include <stdio.h>
#include <unistd.h>
#define Sleep(ms) usleep((ms)*1000)
#include <string.h>
#include <time.h>
#include <dlfcn.h>
#define GetProcAddress dlsym
#define LoadLibraryA(name) dlopen("libvulkan.so", RTLD_NOW)
#define publish(a,b) rename(a,b)
#ifndef DURATION
#define DURATION 1500
#endif
static uint64_t clock_ms(void) {
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    return t.tv_sec * 1000ULL + t.tv_nsec / 1000000;
}
#endif

#define WORDS (2u * 1024 * 1024)
#define BYTES (WORDS * 4)
#define SEED 0x1234abcdu
static const uint32_t shader[] = {
#include "check.inc"
};
static VkPhysicalDeviceProperties props;
static VkPhysicalDeviceMemoryProperties memory;
static VkQueueFamilyProperties queues[64];
static VkExtensionProperties extensions[1024];
static uint32_t extCount, swapchain, budget, passes, verified, elapsed;
static unsigned long long allocated, peak;
#ifdef _WIN32
#define U64 "%I64u"
#else
#define U64 "%llu"
#endif
enum { COMPUTE, PRESSURE, CHURN, TEXTURE, DESCRIPTORS, GRAPHICS, TEXTURE_MEMORY, GRAPHICS_PRESSURE, STREAMING, MIXED };
static unsigned mode, request, step, tested, option;
static unsigned frames, uploads, revisits;
static int usesTextures(void) {
    return mode == TEXTURE || mode == TEXTURE_MEMORY || mode == STREAMING || mode == MIXED;
}
#include "bc-results.h"
static char bc[] = "-------";
static const char *stage = "loader";
static int code;
static uint32_t mismatch = UINT32_MAX;
static uint64_t lastBeat;

static void heartbeat(const char *phase) {
    stage = phase;
    if (allocated > peak) peak = allocated;
    FILE *f = fopen("status.tmp", "wb");
    if (!f) return;
    fprintf(f, "{\"phase\":\"%s\",\"ydc\":true,\"elapsedMs\":%u,\"passes\":%u,\"bytes\":" U64 ",\"mode\":%u,\"request\":%u,\"step\":%u,\"verified\":%u,\"peak\":" U64 ",\"tested\":%u,\"option\":%u",
            phase, elapsed, passes, allocated, mode, request, step, verified, peak, tested, option);
    writeFormats(f);
    fprintf(f, "}");
    fclose(f);
    publish("status.tmp","status.json");
    lastBeat = clock_ms();
}

static int finish(const char *error) {
    FILE *f = fopen("result.tmp", "wb");
    if (!f) return 2;
    for (char *p = props.deviceName; *p; ++p)
        if ((unsigned char)*p < 32 || *p == '"' || *p == 92) *p = '_';
    fprintf(f, "{\"ydc\":1,\"done\":%s,\"error\":\"%s\",\"stage\":\"%s\",\"code\":%d,"
            "\"adapter\":\"%s\",\"api\":\"%u.%u.%u\",\"driver\":%u,\"extensions\":%u,"
            "\"swapchain\":%u,\"budget\":%u,\"bc\":\"%s\",\"bytes\":" U64 ",\"elapsedMs\":%u,"
            "\"passes\":%u,\"verified\":%u,\"mismatch\":%u,\"mode\":%u,\"step\":%u,\"peak\":" U64 ",\"tested\":%u,\"option\":%u",
            *error ? "false" : "true", error, stage, code, props.deviceName,
            VK_VERSION_MAJOR(props.apiVersion), VK_VERSION_MINOR(props.apiVersion),
            VK_VERSION_PATCH(props.apiVersion), props.driverVersion, extCount,
            swapchain, budget, bc, allocated, elapsed, passes, verified, mismatch, mode, step, peak, tested, option);
    writeFormats(f);
    fprintf(f, "}");
    fclose(f);
    publish("result.tmp","result.json");
    return *error != 0;
}

#define VK_FN(fn) static PFN_##fn fn;
#include "functions.inc"
#undef VK_FN
#define LOAD(fn) fn = (PFN_##fn)GetProcAddress(lib, #fn); if (!fn) return finish(#fn " unavailable")
#define VK(fn, ...) do { code = fn(__VA_ARGS__); if (code != VK_SUCCESS) \
    return finish(code == VK_ERROR_DEVICE_LOST ? "VK_ERROR_DEVICE_LOST" : #fn); } while (0)

static VkPhysicalDevice gpu;
static VkDevice device;
static VkQueue queue;
static unsigned family;
static const VkFormat formats[] = {VK_FORMAT_BC1_RGBA_UNORM_BLOCK, VK_FORMAT_BC2_UNORM_BLOCK,
    VK_FORMAT_BC3_UNORM_BLOCK, VK_FORMAT_BC4_UNORM_BLOCK, VK_FORMAT_BC5_UNORM_BLOCK,
    VK_FORMAT_BC6H_UFLOAT_BLOCK, VK_FORMAT_BC7_UNORM_BLOCK};
#include "stress.h"

static int probe(void) {
    if ((mode == PRESSURE || mode == GRAPHICS_PRESSURE) && !option) option = 8192;
    if (((mode == PRESSURE || mode == GRAPHICS_PRESSURE) && option != 2048 && option != 4096 && option != 8192) ||
        (mode == TEXTURE && option > 7)) return finish("Invalid test option");
    heartbeat("loader");
    void *lib = LoadLibraryA("vulkan-1.dll");
    if (!lib) return finish("vulkan-1.dll unavailable");
#define VK_FN(fn) LOAD(fn);
#include "functions.inc"
#undef VK_FN

    heartbeat("instance");
    VkInstance instance;
    VkInstanceCreateInfo ci = {VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO};
    VK(vkCreateInstance, &ci, NULL, &instance);
    uint32_t count = 0;
    VK(vkEnumeratePhysicalDevices, instance, &count, NULL);
    if (!count || count > 32) return finish("No usable Vulkan device");
    VkPhysicalDevice devices[32];
    VK(vkEnumeratePhysicalDevices, instance, &count, devices);
    gpu = devices[0];
    vkGetPhysicalDeviceProperties(gpu, &props);
    heartbeat("capabilities");
    VK(vkEnumerateDeviceExtensionProperties, gpu, NULL, &extCount, NULL);
    if (extCount > 1024) return finish("Extension list too large");
    VK(vkEnumerateDeviceExtensionProperties, gpu, NULL, &extCount, extensions);
    for (unsigned i = 0; i < extCount; ++i) {
        if (!strcmp(extensions[i].extensionName, "VK_KHR_swapchain")) swapchain = 1;
        if (!strcmp(extensions[i].extensionName, "VK_EXT_memory_budget")) budget = 1;
    }
    for (unsigned i = 0; i < 7; ++i) {
        VkFormatProperties format;
        vkGetPhysicalDeviceFormatProperties(gpu, formats[i], &format);
        if (format.optimalTilingFeatures & VK_FORMAT_FEATURE_SAMPLED_IMAGE_BIT) bc[i] = '1' + i;
    }
    count = 64;
    vkGetPhysicalDeviceQueueFamilyProperties(gpu, &count, queues);
    VkQueueFlags required = mode == MIXED ? VK_QUEUE_GRAPHICS_BIT | VK_QUEUE_COMPUTE_BIT :
        (mode == GRAPHICS || mode == GRAPHICS_PRESSURE) ? VK_QUEUE_GRAPHICS_BIT : VK_QUEUE_COMPUTE_BIT;
    while (family < count && (queues[family].queueFlags & required) != required) ++family;
    if (family == count) return finish("No suitable queue");
    float priority = 1;
    VkDeviceQueueCreateInfo qci = {VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO, NULL, 0, family, 1, &priority};
    VkDeviceCreateInfo dc = {VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO, NULL, 0, 1, &qci};
    VkPhysicalDeviceFeatures features = {0};
    if (usesTextures()) {
        VkPhysicalDeviceFeatures supported;
        vkGetPhysicalDeviceFeatures(gpu, &supported);
        features.textureCompressionBC = supported.textureCompressionBC;
        dc.pEnabledFeatures = &features;
    }
    VK(vkCreateDevice, gpu, &dc, NULL, &device);
    vkGetDeviceQueue(device, family, 0, &queue);

    if (mode != COMPUTE) {
        vkGetPhysicalDeviceMemoryProperties(gpu, &memory);
        int result = stress();
        if (result) return result;
        heartbeat("cleanup");
        vkDestroyDevice(device, NULL);
        vkDestroyInstance(instance, NULL);
        stage = "done";
        return finish("");
    }
    heartbeat("memory");
    VkBufferCreateInfo bi = {VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO, NULL, 0, BYTES,
        VK_BUFFER_USAGE_STORAGE_BUFFER_BIT | VK_BUFFER_USAGE_TRANSFER_DST_BIT};
    VkBuffer buffer;
    VK(vkCreateBuffer, device, &bi, NULL, &buffer);
    VkMemoryRequirements req;
    vkGetBufferMemoryRequirements(device, buffer, &req);
    vkGetPhysicalDeviceMemoryProperties(gpu, &memory);
    unsigned type = 0, flags = VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT;
    while (type < memory.memoryTypeCount && (!(req.memoryTypeBits & (1u << type)) ||
           (memory.memoryTypes[type].propertyFlags & flags) != flags)) ++type;
    if (type == memory.memoryTypeCount) return finish("No coherent host-visible buffer memory");
    VkMemoryAllocateInfo ai = {VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO, NULL, req.size, type};
    VkDeviceMemory mem;
    VK(vkAllocateMemory, device, &ai, NULL, &mem);
    allocated = (uint32_t)req.size;
    VK(vkBindBufferMemory, device, buffer, mem, 0);
    void *mapped;
    VK(vkMapMemory, device, mem, 0, BYTES, 0, &mapped);

    heartbeat("pipeline");
    VkDescriptorSetLayoutBinding binding = {0, VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 1, VK_SHADER_STAGE_COMPUTE_BIT};
    VkDescriptorSetLayoutCreateInfo li = {VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO, NULL, 0, 1, &binding};
    VkDescriptorSetLayout setLayout;
    VK(vkCreateDescriptorSetLayout, device, &li, NULL, &setLayout);
    VkPipelineLayoutCreateInfo pi = {VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO, NULL, 0, 1, &setLayout};
    VkPipelineLayout layout;
    VK(vkCreatePipelineLayout, device, &pi, NULL, &layout);
    VkShaderModuleCreateInfo si = {VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO, NULL, 0, sizeof(shader), shader};
    VkShaderModule module;
    VK(vkCreateShaderModule, device, &si, NULL, &module);
    VkComputePipelineCreateInfo pc = {VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO, NULL, 0,
        {VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO, NULL, 0, VK_SHADER_STAGE_COMPUTE_BIT, module, "main"}, layout};
    VkPipeline pipeline;
    VK(vkCreateComputePipelines, device, VK_NULL_HANDLE, 1, &pc, NULL, &pipeline);
    VkDescriptorPoolSize size = {VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 1};
    VkDescriptorPoolCreateInfo poolInfo = {VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO, NULL, 0, 1, 1, &size};
    VkDescriptorPool pool;
    VK(vkCreateDescriptorPool, device, &poolInfo, NULL, &pool);
    VkDescriptorSetAllocateInfo alloc = {VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO, NULL, pool, 1, &setLayout};
    VkDescriptorSet set;
    VK(vkAllocateDescriptorSets, device, &alloc, &set);
    VkDescriptorBufferInfo range = {buffer, 0, BYTES};
    VkWriteDescriptorSet write = {VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET, NULL, set, 0, 0, 1,
        VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, NULL, &range};
    vkUpdateDescriptorSets(device, 1, &write, 0, NULL);

    heartbeat("commands");
    VkCommandPoolCreateInfo cp = {VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO, NULL, 0, family};
    VkCommandPool commands;
    VK(vkCreateCommandPool, device, &cp, NULL, &commands);
    VkCommandBufferAllocateInfo cb = {VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO, NULL, commands,
        VK_COMMAND_BUFFER_LEVEL_PRIMARY, 2};
    VkCommandBuffer cmd[2];
    VK(vkAllocateCommandBuffers, device, &cb, cmd);
    for (unsigned n = 0; n < 2; ++n) {
        VkCommandBufferBeginInfo begin = {VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
        VK(vkBeginCommandBuffer, cmd[n], &begin);
        vkCmdFillBuffer(cmd[n], buffer, 0, BYTES, SEED + n);
        VkMemoryBarrier toShader = {VK_STRUCTURE_TYPE_MEMORY_BARRIER, NULL, VK_ACCESS_TRANSFER_WRITE_BIT,
            VK_ACCESS_SHADER_READ_BIT | VK_ACCESS_SHADER_WRITE_BIT};
        vkCmdPipelineBarrier(cmd[n], VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
            0, 1, &toShader, 0, NULL, 0, NULL);
        vkCmdBindPipeline(cmd[n], VK_PIPELINE_BIND_POINT_COMPUTE, pipeline);
        vkCmdBindDescriptorSets(cmd[n], VK_PIPELINE_BIND_POINT_COMPUTE, layout, 0, 1, &set, 0, NULL);
        vkCmdDispatch(cmd[n], WORDS / 64, 1, 1);
        VkMemoryBarrier toHost = {VK_STRUCTURE_TYPE_MEMORY_BARRIER, NULL, VK_ACCESS_SHADER_WRITE_BIT, VK_ACCESS_HOST_READ_BIT};
        vkCmdPipelineBarrier(cmd[n], VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, VK_PIPELINE_STAGE_HOST_BIT,
            0, 1, &toHost, 0, NULL, 0, NULL);
        VK(vkEndCommandBuffer, cmd[n]);
    }
    VkFenceCreateInfo fi = {VK_STRUCTURE_TYPE_FENCE_CREATE_INFO};
    VkFence fence;
    VK(vkCreateFence, device, &fi, NULL, &fence);
    heartbeat("compute");
    uint64_t startTime = clock_ms();
    for (;;) {
        unsigned n = passes & 1;
        VkSubmitInfo submit = {VK_STRUCTURE_TYPE_SUBMIT_INFO, NULL, 0, NULL, NULL, 1, &cmd[n]};
        VK(vkQueueSubmit, queue, 1, &submit, fence);
        VK(vkWaitForFences, device, 1, &fence, VK_TRUE, 5000000000ULL);
        VK(vkResetFences, device, 1, &fence);
        elapsed = (uint32_t)(clock_ms() - startTime);
        // Full readback for both seeds and the last pass. Rotate the sample between them.
        int last = elapsed >= DURATION && passes > 1;
        unsigned stride = passes < 2 || last ? 1 : 1024;
        for (unsigned i = passes % stride; i < WORDS; i += stride) {
            uint32_t x = (SEED + n) ^ i;
            for (unsigned j = 0; j < 32; ++j) x = (x ^ (x >> 16)) * 0x7feb352du + j;
            if (((volatile uint32_t *)mapped)[i] != x) {
                mismatch = i;
                return finish("GPU readback mismatch");
            }
        }
        ++passes;
        if (stride == 1) ++verified;
        if (last) break;
        if (clock_ms() - lastBeat >= 400) heartbeat("compute");
    }
    heartbeat("cleanup");
    vkDestroyFence(device, fence, NULL);
    vkDestroyCommandPool(device, commands, NULL);
    vkDestroyDescriptorPool(device, pool, NULL);
    vkDestroyPipeline(device, pipeline, NULL);
    vkDestroyShaderModule(device, module, NULL);
    vkDestroyPipelineLayout(device, layout, NULL);
    vkDestroyDescriptorSetLayout(device, setLayout, NULL);
    vkUnmapMemory(device, mem);
    vkDestroyBuffer(device, buffer, NULL);
    vkFreeMemory(device, mem, NULL);
    vkDestroyDevice(device, NULL);
    vkDestroyInstance(instance, NULL);
    stage = "done";
    return finish("");
}

#ifdef _WIN32
void start(void) {
    char path[512];
    unsigned len = GetModuleFileNameA(NULL, path, sizeof(path));
    if (!len || len >= sizeof(path)) ExitProcess(2);
    while (len && path[len - 1] != 92) --len;
    path[len] = 0;
    if (!SetCurrentDirectoryA(path)) ExitProcess(2);
    FILE *config = fopen("ydc-mode.txt", "rb");
    if (!config || fscanf(config, "%u %u", &mode, &option) != 2 || mode > MIXED) ExitProcess(finish("Invalid mode"));
    fclose(config);
    ExitProcess(probe());
}
#else
int main(int argc, char **argv) {
    if (argc > 1) mode = (unsigned)(argv[1][0] - '0');
    if (argc > 2 && sscanf(argv[2], "%u", &option) != 1) return 2;
    return mode <= MIXED ? probe() : 2;
}
#endif
