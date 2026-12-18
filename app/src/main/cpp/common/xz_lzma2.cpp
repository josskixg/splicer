#include "common/xz_lzma2.hpp"

#include <algorithm>

namespace splicer::xz {

namespace {

inline void FillProbs(uint16_t* arr, size_t count) {
    for (size_t i = 0; i < count; ++i) arr[i] = 1024U;
}

} // namespace

void Lzma2Decoder::LenDecoder::Reset() {
    choice = 1024U;
    choice2 = 1024U;
    FillProbs(&low[0][0], 16U * 8U);
    FillProbs(&mid[0][0], 16U * 8U);
    FillProbs(high, 256U);
}

bool Lzma2Decoder::RangeReader::Init(const uint8_t* data, size_t len) {
    if (len < 5U || data[0] != 0x00U) {
        corrupt = true;
        return false;
    }
    range = 0xFFFFFFFFU;
    code = (static_cast<uint32_t>(data[1]) << 24U) |
           (static_cast<uint32_t>(data[2]) << 16U) |
           (static_cast<uint32_t>(data[3]) << 8U) |
           static_cast<uint32_t>(data[4]);
    ptr = data + 5U;
    end = data + len;
    corrupt = false;
    return true;
}

void Lzma2Decoder::RangeReader::Normalize() {
    if (range < 0x01000000U) {
        if (ptr >= end) {
            corrupt = true;
            return;
        }
        range <<= 8U;
        code = (code << 8U) | static_cast<uint32_t>(*ptr++);
    }
}

uint32_t Lzma2Decoder::RangeReader::Bit(uint16_t& prob) {
    Normalize();
    if (corrupt) return 0U;
    const uint32_t bound = (range >> 11U) * static_cast<uint32_t>(prob);
    if (code < bound) {
        range = bound;
        prob = static_cast<uint16_t>(prob + ((2048U - prob) >> 5U));
        return 0U;
    }
    range -= bound;
    code -= bound;
    prob = static_cast<uint16_t>(prob - (prob >> 5U));
    return 1U;
}

uint32_t Lzma2Decoder::RangeReader::DirectBits(int count) {
    uint32_t res = 0U;
    for (int i = 0; i < count; ++i) {
        Normalize();
        if (corrupt) return 0U;
        range >>= 1U;
        code -= range;
        const uint32_t mask = 0U - (code >> 31U);
        code += range & mask;
        res = (res << 1U) | ((mask + 1U) & 1U);
    }
    return res;
}

uint32_t Lzma2Decoder::RangeReader::BitTree(uint16_t* probs, int bits) {
    uint32_t m = 1U;
    for (int i = 0; i < bits; ++i) m = (m << 1U) | Bit(probs[m]);
    return m - (1U << bits);
}

uint32_t Lzma2Decoder::RangeReader::ReverseBitTree(uint16_t* probs, int bits) {
    uint32_t m = 1U;
    uint32_t sym = 0U;
    for (int i = 0; i < bits; ++i) {
        const uint32_t b = Bit(probs[m]);
        m = (m << 1U) | b;
        sym |= (b << i);
    }
    return sym;
}

bool Lzma2Decoder::Init(uint32_t dict_size) {
    uint32_t cap = 4096U;
    const uint32_t target = std::clamp(dict_size, 4096U, 128U * 1024U * 1024U);
    while (cap < target) cap <<= 1U;
    dict_size_ = target;
    dict_mask_ = cap - 1U;
    dict_.assign(cap, 0U);
    lit_probs_.assign(0x300U << 4U, 1024U);
    ResetDictionary();
    return true;
}

void Lzma2Decoder::ResetDictionary() {
    dict_pos_ = 0;
    total_out_ = 0;
    has_props_ = false;
    ResetProbabilities();
}

void Lzma2Decoder::ResetProbabilities() {
    state_ = 0;
    rep_[0] = rep_[1] = rep_[2] = rep_[3] = 0;
    FillProbs(&is_match_[0][0], 12U * 16U);
    FillProbs(is_rep_, 12U);
    FillProbs(is_rep0_, 12U);
    FillProbs(is_rep1_, 12U);
    FillProbs(is_rep2_, 12U);
    FillProbs(&is_rep0_long_[0][0], 12U * 16U);
    FillProbs(&pos_slot_[0][0], 4U * 64U);
    FillProbs(pos_special_, 115U);
    FillProbs(pos_align_, 16U);
    match_len_.Reset();
    rep_len_.Reset();
    FillProbs(lit_probs_.data(), lit_probs_.size());
}

void Lzma2Decoder::ResetStateAndProps(uint8_t prop_byte, bool reset_probs_only) {
    if (!reset_probs_only) {
        const uint32_t pb = prop_byte / 45U;
        const uint32_t rem = prop_byte % 45U;
        const uint32_t lp = rem / 9U;
        const uint32_t lc = rem % 9U;
        lc_ = lc;
        lp_ = lp;
        pb_ = pb;
        has_props_ = (prop_byte < 225U && lc + lp <= 4U);
    }
    ResetProbabilities();
}

uint32_t Lzma2Decoder::DecodeLen(RangeReader& rc, LenDecoder& ld, uint32_t pos_state) {
    if (rc.Bit(ld.choice) == 0U) return 2U + rc.BitTree(ld.low[pos_state], 3);
    if (rc.Bit(ld.choice2) == 0U) return 10U + rc.BitTree(ld.mid[pos_state], 3);
    return 18U + rc.BitTree(ld.high, 8);
}

uint8_t Lzma2Decoder::PeekDict(uint32_t dist) const {
    return dict_[(dict_pos_ - dist - 1U) & dict_mask_];
}

void Lzma2Decoder::PushDictByte(uint8_t b, std::vector<uint8_t>& out_chunk) {
    dict_[dict_pos_ & dict_mask_] = b;
    dict_pos_ = (dict_pos_ + 1U) & dict_mask_;
    ++total_out_;
    out_chunk.push_back(b);
}

bool Lzma2Decoder::AppendUncompressedChunk(
    const uint8_t* raw_data, size_t len, bool reset_dict, std::vector<uint8_t>& out_chunk) {
    if (reset_dict) ResetDictionary();
    out_chunk.clear();
    out_chunk.reserve(len);
    for (size_t i = 0; i < len; ++i) PushDictByte(raw_data[i], out_chunk);
    return true;
}

bool Lzma2Decoder::DecodeCompressedChunk(
    const uint8_t* comp_data, size_t comp_len, size_t uncomp_len, std::vector<uint8_t>& out_chunk) {
    if (!has_props_) return false;
    RangeReader rc;
    if (!rc.Init(comp_data, comp_len)) return false;

    out_chunk.clear();
    out_chunk.reserve(uncomp_len);
    const uint32_t pos_mask = (1U << pb_) - 1U;
    const uint32_t lp_mask = (1U << lp_) - 1U;
    size_t produced = 0;

    while (produced < uncomp_len && !rc.corrupt) {
        const uint32_t pos_state = static_cast<uint32_t>(total_out_) & pos_mask;
        if (rc.Bit(is_match_[state_][pos_state]) == 0U) {
            const uint8_t prev = (total_out_ > 0U) ? PeekDict(0U) : 0U;
            const uint32_t lit_idx = ((static_cast<uint32_t>(total_out_) & lp_mask) << lc_) |
                                     (static_cast<uint32_t>(prev) >> (8U - lc_));
            uint16_t* probs = &lit_probs_[lit_idx * 0x300U];
            uint32_t sym = 1U;
            if (state_ < 7U) {
                while (sym < 0x100U) sym = (sym << 1U) | rc.Bit(probs[sym]);
            } else {
                uint32_t match_byte = static_cast<uint32_t>(PeekDict(rep_[0])) << 1U;
                uint32_t offset = 0x100U;
                while (sym < 0x100U) {
                    const uint32_t mbit = match_byte & offset;
                    match_byte <<= 1U;
                    const uint32_t bit = rc.Bit(probs[offset + mbit + sym]);
                    sym = (sym << 1U) | bit;
                    if ((mbit >> 8U) != bit) offset = 0U;
                }
            }
            PushDictByte(static_cast<uint8_t>(sym & 0xFFU), out_chunk);
            ++produced;
            state_ = (state_ < 4U) ? 0U : ((state_ < 10U) ? (state_ - 3U) : (state_ - 6U));
        } else {
            uint32_t len = 0U;
            if (rc.Bit(is_rep_[state_]) == 1U) {
                if (rc.Bit(is_rep0_[state_]) == 0U) {
                    if (rc.Bit(is_rep0_long_[state_][pos_state]) == 0U) {
                        if (rep_[0] >= total_out_ || rep_[0] >= dict_size_) return false;
                        PushDictByte(PeekDict(rep_[0]), out_chunk);
                        ++produced;
                        state_ = (state_ < 7U) ? 9U : 11U;
                        continue;
                    }
                } else {
                    uint32_t dist = 0U;
                    if (rc.Bit(is_rep1_[state_]) == 0U) {
                        dist = rep_[1];
                    } else if (rc.Bit(is_rep2_[state_]) == 0U) {
                        dist = rep_[2];
                        rep_[2] = rep_[1];
                    } else {
                        dist = rep_[3];
                        rep_[3] = rep_[2];
                        rep_[2] = rep_[1];
                    }
                    rep_[1] = rep_[0];
                    rep_[0] = dist;
                }
                len = DecodeLen(rc, rep_len_, pos_state);
                state_ = (state_ < 7U) ? 8U : 11U;
            } else {
                rep_[3] = rep_[2];
                rep_[2] = rep_[1];
                rep_[1] = rep_[0];
                len = DecodeLen(rc, match_len_, pos_state);
                state_ = (state_ < 7U) ? 7U : 10U;
                const uint32_t len_ctx = std::min<uint32_t>(len - 2U, 3U);
                const uint32_t slot = rc.BitTree(pos_slot_[len_ctx], 6);
                if (slot >= 4U) {
                    const uint32_t extra = (slot >> 1U) - 1U;
                    uint32_t dist = (2U | (slot & 1U)) << extra;
                    if (slot < 14U) {
                        dist += rc.ReverseBitTree(&pos_special_[dist - slot], static_cast<int>(extra));
                    } else {
                        dist += rc.DirectBits(static_cast<int>(extra - 4U)) << 4U;
                        dist += rc.ReverseBitTree(pos_align_, 4);
                    }
                    rep_[0] = dist;
                } else {
                    rep_[0] = slot;
                }
            }
            if (rep_[0] >= total_out_ || rep_[0] >= dict_size_ || produced + len > uncomp_len) return false;
            for (uint32_t k = 0; k < len; ++k) PushDictByte(PeekDict(rep_[0]), out_chunk);
            produced += len;
        }
    }
    return !rc.corrupt && produced == uncomp_len;
}

} // namespace splicer::xz
