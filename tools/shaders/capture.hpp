// Adapt the guest Vulkan layer to the cache produced by this game's replay worker.
#include <atomic>
#include <fcntl.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>
#include <chrono>
#include <unordered_map>
#include <mutex>
#include <cstdio>
#include <cstdlib>
#include <cstring>

namespace Yurn {
static int output(const char *variable) {
    auto path = getenv(variable);
    return path ? open(path, O_APPEND | O_CREAT | O_WRONLY | O_CLOEXEC | O_NOFOLLOW, 0600) : -1;
}

static void event(const char *kind, uint64_t id, unsigned count, int result, long elapsed) {
    static int fd = output("YURN_SHADER_EVENTS");
    if (fd >= 0) {
        char line[192];
        int n = snprintf(line, sizeof(line),
            "[YurnShader] pid=%d event=%s id=%llu count=%u result=%d ms=%ld\n",
            getpid(), kind, (unsigned long long)id, count, result, elapsed);
        if (n > 0 && n < int(sizeof(line))) (void)write(fd, line, n);
    }
    if (result == VK_ERROR_DEVICE_LOST) {
        int lost = output("YURN_SHADER_LOST");
        if (lost >= 0) close(lost);
    }
}

struct Cache {
    VkPipelineCache handle;
    PFN_vkDestroyPipelineCache destroy;
};
static std::mutex guard;
static std::unordered_map<VkDevice, Cache> caches;

static void attach(VkDevice device, const VkPhysicalDeviceProperties &gpu, PFN_vkGetDeviceProcAddr lookup) {
    const char *path = getenv("YURN_SHADER_INPUT");
    if (!path) return;
    int fd = open(path, O_RDONLY | O_CLOEXEC | O_NOFOLLOW);
    if (fd < 0) return;
    struct stat s{};
    if (fstat(fd, &s) || !S_ISREG(s.st_mode) || s.st_size < 32 || s.st_size > 512LL*1024*1024) {
        close(fd);
        return;
    }
    auto size = size_t(s.st_size);
    void *data = mmap(nullptr, size, PROT_READ, MAP_PRIVATE, fd, 0);
    close(fd);
    if (data == MAP_FAILED) return;
    auto header = static_cast<const VkPipelineCacheHeaderVersionOne *>(data);
    auto create = reinterpret_cast<PFN_vkCreatePipelineCache>(lookup(device, "vkCreatePipelineCache"));
    auto destroy = reinterpret_cast<PFN_vkDestroyPipelineCache>(lookup(device, "vkDestroyPipelineCache"));
    if (create && destroy && header->headerSize == sizeof(*header) &&
        header->headerVersion == VK_PIPELINE_CACHE_HEADER_VERSION_ONE &&
        header->vendorID == gpu.vendorID && header->deviceID == gpu.deviceID &&
        !memcmp(header->pipelineCacheUUID, gpu.pipelineCacheUUID, VK_UUID_SIZE)) {
        VkPipelineCacheCreateInfo info{VK_STRUCTURE_TYPE_PIPELINE_CACHE_CREATE_INFO};
        info.initialDataSize = size;
        info.pInitialData = data;
        VkPipelineCache handle = VK_NULL_HANDLE;
        auto result = create(device, &info, nullptr, &handle);
        event("cache", 0, 0, result, 0);
        if (result == VK_SUCCESS) {
            std::lock_guard<std::mutex> lock(guard);
            caches[device] = {handle, destroy};
        }
    }
    munmap(data, size);
}

static void detach(VkDevice device) {
    Cache cache{};
    {
        std::lock_guard<std::mutex> lock(guard);
        auto it = caches.find(device);
        if (it == caches.end()) return;
        cache = it->second;
        caches.erase(it);
    }
    cache.destroy(device, cache.handle, nullptr);
}

template<typename Fn>
static VkResult compile(VkDevice device, VkPipelineCache cache, const char *kind, unsigned count, Fn fn) {
    if (!cache) {
        std::lock_guard<std::mutex> lock(guard);
        auto it = caches.find(device);
        if (it != caches.end()) cache = it->second.handle;
    }
    static std::atomic<uint64_t> sequence{0};
    uint64_t id = (sequence.fetch_add(1, std::memory_order_relaxed) << 1) | (kind[0] == 'g');
    using clock = std::chrono::steady_clock;
    auto start = clock::now();
    event(kind, id, count, 0, 0);
    auto res = fn(cache);
    event("end", id, count, res, std::chrono::duration_cast<std::chrono::milliseconds>(clock::now()-start).count());
    return res;
}
}
