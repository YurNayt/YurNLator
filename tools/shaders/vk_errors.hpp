#pragma once

#include <vulkan/vulkan_core.h>
#include "vk_resources.hpp"
#include <array>
#include <type_traits>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <fcntl.h>
#include <map>
#include <mutex>
#include <string>
#include <sys/syscall.h>
#include <time.h>
#include <unistd.h>
#include <vector>

namespace yurn_errors {
using Ns = unsigned long long;
inline Ns now(clockid_t clock) {
    timespec t{};
    clock_gettime(clock, &t);
    return Ns(t.tv_sec) * 1000000000ULL + t.tv_nsec;
}

inline bool incident(VkResult r) {
    return r < 0 || r == VK_SUBOPTIMAL_KHR;
}

inline const char *label(VkResult r) {
    switch (r) {
#define NAME(code) case code: return #code
        NAME(VK_SUCCESS);
        NAME(VK_NOT_READY);
        NAME(VK_TIMEOUT);
        NAME(VK_SUBOPTIMAL_KHR);
        NAME(VK_ERROR_OUT_OF_DATE_KHR);
        NAME(VK_ERROR_DEVICE_LOST);
        NAME(VK_ERROR_SURFACE_LOST_KHR);
        NAME(VK_ERROR_OUT_OF_HOST_MEMORY);
        NAME(VK_ERROR_OUT_OF_DEVICE_MEMORY);
        NAME(VK_ERROR_OUT_OF_POOL_MEMORY);
        NAME(VK_ERROR_FRAGMENTED_POOL);
        NAME(VK_ERROR_INITIALIZATION_FAILED);
        NAME(VK_ERROR_FORMAT_NOT_SUPPORTED);
        NAME(VK_PIPELINE_COMPILE_REQUIRED);
#undef NAME
        default: return "VkResult";
    }
}

struct Call {
    Ns start, duration;
    long tid;
    const char *function;
    VkResult result;
    std::vector<VkResult> present;
    Details details;
};

struct Counter {
    Ns calls = 0, last = 0;
};

// One slot per completed API call, including all of a present's per-swapchain results.
class Recorder {
    std::array<Call, 512> history{};
    Ns serial = 0, notReady = 0, timeout = 0;
    std::map<VkResult, Counter> counts;
    std::mutex lock;
    const std::string prefix;

    bool observe(VkResult value) {
        if (!incident(value)) return false;
        Counter &count = counts[value];
        if (count.last == serial) return false; // aggregate and pResults may report the same failure
        count.last = serial;
        return ++count.calls == 1;
    }

    // Report only file names of mapped graphics modules. A mapped library
    // alone does not establish which dispatch chain handled a particular call.
    static void modules(FILE *out) {
        FILE *maps = fopen("/proc/self/maps", "r");
        if (!maps) { fputs("MODULES unavailable\n", out); return; }
        char line[2048], previous[256]{};
        unsigned count = 0;
        while (count < 128 && fgets(line, sizeof(line), maps)) {
            const char *path = strrchr(line, '/');
            if (!path || !strstr(++path, ".so")) continue;
            char name[256], lower[256];
            size_t i = 0;
            while (i < sizeof(name) - 1 && path[i] && path[i] != '\n' && path[i] != ' ') {
                unsigned char c = path[i];
                name[i] = c >= 33 && c <= 126 ? char(c) : '_';
                lower[i] = c >= 'A' && c <= 'Z' ? char(c + 32) : name[i];
                ++i;
            }
            name[i] = lower[i] = 0;
            if (!strcmp(previous, name)) continue;
            for (const char *token : {"vulkan", "vk_layer", "vklayer", "wrapper", "adapter", "mali",
                                      "panvk", "turnip", "freedreno", "adreno", "yurn", "bcn", "libvk"}) {
                if (!strstr(lower, token)) continue;
                fprintf(out, "MODULE mapped=%s\n", name);
                strcpy(previous, name);
                ++count;
                break;
            }
        }
        fclose(maps);
        fprintf(out, "MODULES found=%u\n", count);
    }

    void dump(const Resources *resources) {
        const Ns mono = now(CLOCK_MONOTONIC);
        const Ns wall = now(CLOCK_REALTIME);
        const int pid = getpid();
        const std::string path = prefix + "-" + std::to_string(pid) + ".log";
        const int fd = open(path.c_str(), O_WRONLY | O_APPEND | O_CREAT | O_CLOEXEC | O_NOFOLLOW, 0600);
        if (fd < 0) return;
        FILE *f = fdopen(fd, "a");
        if (!f) { close(fd); return; }
        fprintf(f, "BEGIN pid=%d seq=%llu CLOCK_MONOTONIC=%llu.%09llu\n"
                   "CLOCK_REALTIME=%llu.%09llu\n"
                   "VK_NOT_READY_ns=%llu VK_TIMEOUT_ns=%llu\n",
                pid, serial, mono/1000000000, mono%1000000000,
                wall/1000000000, wall%1000000000, notReady, timeout);
        for (const auto &entry : counts)
            fprintf(f, "%s code=%d %s calls=%llu repeats=%llu\n",
                    entry.second.last == serial && entry.second.calls == 1 ? "trigger" : "count",
                    int(entry.first), label(entry.first), entry.second.calls, entry.second.calls - 1);
        modules(f);
        if (resources) resources->printRecent(f);
        const Ns first = serial > history.size() ? serial - history.size() : 0;
        for (Ns i = first; i < serial; ++i) {
            const Call &c = history[i % history.size()];
            fprintf(f, "seq=%llu mono_ns=%llu tid=%ld %s", i + 1, c.start, c.tid, c.function);
            if (c.details.isAddress) fputs(" VkDeviceAddress", f);
            else if (c.details.isVoid) fputs(" void", f);
            else fprintf(f, " VkResult=%d %s", int(c.result), label(c.result));
            fprintf(f, " duration_ns=%llu", c.duration);
            c.details.print(f);
            for (size_t j = 0; j < c.present.size(); ++j)
                fprintf(f, " pResults[%zu]=%d(%s)", j, int(c.present[j]), label(c.present[j]));
            fputc('\n', f);
        }
        fputs("END\n", f);
        fclose(f);
    }

public:
    explicit Recorder(const char *path) : prefix(path ? path : "") {}

    void record(const char *name, Ns start, Ns end, VkResult value,
                const VkPresentInfoKHR *info = nullptr) {
        record(name, start, end, value, info, [](Details &, Ns) {});
    }

    template<class Capture>
    void record(const char *name, Ns start, Ns end, VkResult value,
                const VkPresentInfoKHR *info, Capture capture, const Resources *resources = nullptr) {
        if (prefix.empty()) return;
        const long tid = syscall(SYS_gettid);
        std::lock_guard<std::mutex> guard(lock);
        Call &c = history[serial++ % history.size()];
        c.start = start;
        c.duration = end - start;
        c.tid = tid;
        c.function = name;
        c.result = value;
        c.details.clear();
        c.details.startNs = start;
        c.details.endNs = end;
        c.details.threadId = tid;
        c.present.clear();
        capture(c.details, serial);
        if (info && info->pResults)
            c.present.assign(info->pResults, info->pResults + info->swapchainCount);
        if (value == VK_NOT_READY) notReady += c.duration;
        if (value == VK_TIMEOUT) timeout += c.duration;
        bool fresh = observe(value);
        for (VkResult r : c.present) fresh |= observe(r);
        if (fresh) dump(resources);
    }
};
} // namespace yurn_errors
