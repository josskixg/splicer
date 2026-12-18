#include "common/xz_bcj.hpp"

namespace splicer::xz {

namespace {

inline uint32_t ReadLe32(const uint8_t* p) {
    return static_cast<uint32_t>(p[0]) |
           (static_cast<uint32_t>(p[1]) << 8U) |
           (static_cast<uint32_t>(p[2]) << 16U) |
           (static_cast<uint32_t>(p[3]) << 24U);
}

inline void WriteLe32(uint8_t* p, uint32_t v) {
    p[0] = static_cast<uint8_t>(v & 0xFFU);
    p[1] = static_cast<uint8_t>((v >> 8U) & 0xFFU);
    p[2] = static_cast<uint8_t>((v >> 16U) & 0xFFU);
    p[3] = static_cast<uint8_t>((v >> 24U) & 0xFFU);
}

size_t DecodeX86Bcj(uint8_t* buf, size_t size, uint32_t& now_pos, uint32_t& prev_mask) {
    if (size < 5U) return 0U;
    static constexpr uint8_t kMaskToAllowed[8] = {1, 1, 1, 0, 1, 0, 0, 0};
    static constexpr uint8_t kMaskToBit[8] = {0, 1, 2, 2, 3, 3, 3, 3};
    const size_t limit = size - 5U;
    size_t prev_pos = static_cast<size_t>(-1);
    size_t pos = 0;
    uint32_t mask = prev_mask & 7U;
    while (pos <= limit) {
        if ((buf[pos] & 0xFEU) != 0xE8U) {
            ++pos;
            continue;
        }
        const size_t offset = pos - prev_pos;
        if (offset > 3U) {
            mask = 0U;
        } else {
            mask = (mask << (offset - 1U)) & 7U;
            if (mask != 0U) {
                const uint8_t test = buf[pos + 4U - kMaskToBit[mask]];
                if (!kMaskToAllowed[mask] || test == 0x00U || test == 0xFFU) {
                    prev_pos = pos;
                    mask = (mask << 1U) | 1U;
                    ++pos;
                    continue;
                }
            }
        }
        prev_pos = pos;
        const uint8_t msb = buf[pos + 4U];
        if (msb == 0x00U || msb == 0xFFU) {
            uint32_t src = ReadLe32(buf + pos + 1U);
            while (true) {
                const uint32_t dest = src - (now_pos + static_cast<uint32_t>(pos) + 5U);
                if (mask == 0U) {
                    src = dest;
                    break;
                }
                const uint32_t b = 24U - kMaskToBit[mask] * 8U;
                const uint32_t top = (dest >> b) & 0xFFU;
                if (top != 0x00U && top != 0xFFU) {
                    src = dest;
                    break;
                }
                src = dest ^ ((1U << (32U - kMaskToBit[mask] * 8U)) - 1U);
            }
            WriteLe32(buf + pos + 1U, (src & 0x00FFFFFFU) | ((src & 0x01000000U) ? 0xFF000000U : 0x00000000U));
            pos += 5U;
            mask = 0U;
        } else {
            mask = (mask << 1U) | 1U;
            ++pos;
        }
    }
    const size_t diff = pos - prev_pos;
    prev_mask = (prev_pos == static_cast<size_t>(-1) || diff > 3U) ? 0U : (mask << (diff - 1U));
    now_pos += static_cast<uint32_t>(pos);
    return pos;
}

size_t DecodeArmBcj(BcjKind kind, uint8_t* buf, size_t size, uint32_t& now_pos) {
    const size_t aligned = size & ~size_t(3U);
    for (size_t i = 0; i < aligned; i += 4U) {
        const uint32_t pc = now_pos + static_cast<uint32_t>(i);
        if (kind == BcjKind::Arm32) {
            if (buf[i + 3U] == 0xEBU) {
                uint32_t src = static_cast<uint32_t>(buf[i]) |
                               (static_cast<uint32_t>(buf[i + 1U]) << 8U) |
                               (static_cast<uint32_t>(buf[i + 2U]) << 16U);
                src <<= 2U;
                uint32_t dest = (src - (pc + 8U)) >> 2U;
                buf[i] = static_cast<uint8_t>(dest & 0xFFU);
                buf[i + 1U] = static_cast<uint8_t>((dest >> 8U) & 0xFFU);
                buf[i + 2U] = static_cast<uint8_t>((dest >> 16U) & 0xFFU);
            }
        } else if (kind == BcjKind::Arm64) {
            uint32_t instr = ReadLe32(buf + i);
            if ((instr & 0xFC000000U) == 0x94000000U) {
                const uint32_t decoded = (instr - (pc >> 2U)) & 0x03FFFFFFU;
                WriteLe32(buf + i, 0x94000000U | decoded);
            } else if ((instr & 0x9F000000U) == 0x90000000U) {
                const uint32_t src = ((instr >> 29U) & 3U) | ((instr >> 3U) & 0x001FFFFCU);
                if (((src + 0x00020000U) & 0x001C0000U) == 0U) {
                    const uint32_t decoded = src - (pc >> 12U);
                    instr &= 0x9000001FU;
                    instr |= (decoded & 3U) << 29U;
                    instr |= (decoded & 0x0003FFFCU) << 3U;
                    if ((decoded & 0x00020000U) != 0U) instr |= 0x00E00000U;
                    WriteLe32(buf + i, instr);
                }
            }
        }
    }
    now_pos += static_cast<uint32_t>(aligned);
    return aligned;
}

} // namespace

void BcjState::Reset(BcjKind k, uint32_t start_offset) {
    kind = k;
    pos = start_offset;
    x86_prev_mask = 0;
    tail.clear();
}

void BcjState::FilterChunk(const uint8_t* data, size_t len, bool is_final, std::vector<uint8_t>& out) {
    out.clear();
    if (kind == BcjKind::None) {
        if (len > 0) out.assign(data, data + len);
        return;
    }
    if (len > 0) tail.insert(tail.end(), data, data + len);
    if (tail.empty()) return;

    const size_t done = (kind == BcjKind::X86)
        ? DecodeX86Bcj(tail.data(), tail.size(), pos, x86_prev_mask)
        : DecodeArmBcj(kind, tail.data(), tail.size(), pos);

    if (done > 0) {
        out.assign(tail.begin(), tail.begin() + static_cast<std::ptrdiff_t>(done));
        tail.erase(tail.begin(), tail.begin() + static_cast<std::ptrdiff_t>(done));
    }
    if (is_final && !tail.empty()) {
        out.insert(out.end(), tail.begin(), tail.end());
        tail.clear();
    }
}

} // namespace splicer::xz
