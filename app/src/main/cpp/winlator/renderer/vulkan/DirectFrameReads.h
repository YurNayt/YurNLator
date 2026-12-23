#pragma once

#include <algorithm>
#include <array>
#include <cstddef>
#include <cstdint>
#include <vector>

// Access only under renderMutex. A slot is reused after its fence signals.
// Never inspect the previous fence while recording or resetting a slot.
template <std::size_t N>
class DirectFrameReads {
    struct Slot {
        std::vector<uintptr_t> buffers;
        bool recording = false;
    };
    std::array<Slot, N> slots;
public:
    void begin(std::size_t slot) {
        slots[slot].buffers.clear();
        slots[slot].recording = true;
    }
    void sample(std::size_t slot, uintptr_t buffer) {
        slots[slot].buffers.push_back(buffer);
    }
    void submit(std::size_t slot) {
        slots[slot].recording = false;
    }
    void cancel(std::size_t slot) {
        if (slots[slot].recording) {
            slots[slot].buffers.clear();
            slots[slot].recording = false;
        }
    }

    template <class FenceReady>
    bool idle(uintptr_t buffer, FenceReady ready) {
        for (std::size_t i = 0; i < N; ++i) {
            auto& slot = slots[i];
            if (std::find(slot.buffers.begin(), slot.buffers.end(), buffer) == slot.buffers.end())
                continue;
            if (slot.recording || !ready(i)) return false;
            slot.buffers.clear();
        }
        return true;
    }
};
