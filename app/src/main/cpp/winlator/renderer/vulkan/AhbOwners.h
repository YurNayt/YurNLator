#pragma once

#include <algorithm>
#include <cstdint>
#include <unordered_map>
#include <vector>

struct AHardwareBuffer;

// Protected by renderMutex. Keep a short history for rotating swapchain images.
// Only the last owner can enqueue the shared import for GPU retirement.
class AhbOwners {
    static constexpr std::size_t historyLimit = 8;
    std::unordered_map<int64_t, std::vector<AHardwareBuffer*>> windows;
    std::unordered_map<AHardwareBuffer*, std::size_t> owners;

    bool release(AHardwareBuffer* buffer) {
        auto it = owners.find(buffer);
        if (--it->second != 0) return false;
        owners.erase(it);
        return true;
    }

public:
    // Called after a successful import or cache hit. The most recent buffer
    // stays pinned until its replacement has been installed.
    AHardwareBuffer* bind(int64_t id, AHardwareBuffer* buffer) {
        auto& recent = windows[id];
        auto it = std::find(recent.begin(), recent.end(), buffer);
        if (it != recent.end()) {
            std::rotate(it, it + 1, recent.end());
            return nullptr;
        }
        ++owners[buffer];
        AHardwareBuffer* retired = nullptr;
        if (recent.size() == historyLimit) {
            if (release(recent.front())) retired = recent.front();
            recent.erase(recent.begin());
        }
        recent.push_back(buffer);
        return retired;
    }

    template<class Retire>
    void remove(int64_t id, Retire retire) {
        auto it = windows.find(id);
        if (it == windows.end()) return;
        for (auto* buffer : it->second)
            if (release(buffer)) retire(buffer);
        windows.erase(it);
    }

    void clear() {
        windows.clear();
        owners.clear();
    }
};
