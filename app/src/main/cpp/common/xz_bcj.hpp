#pragma once

#include <cstddef>
#include <cstdint>
#include <vector>

namespace splicer::xz {

enum class BcjKind : uint8_t {
    None = 0,
    X86 = 0x04,
    Arm32 = 0x07,
    Arm64 = 0x0A
};

struct BcjState {
    BcjKind kind = BcjKind::None;
    uint32_t pos = 0;
    uint32_t x86_prev_mask = 0;
    std::vector<uint8_t> tail;

    void Reset(BcjKind k, uint32_t start_offset);
    void FilterChunk(const uint8_t* data, size_t len, bool is_final, std::vector<uint8_t>& out);
};

} // namespace splicer::xz
