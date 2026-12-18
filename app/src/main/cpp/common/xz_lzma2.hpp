#pragma once

#include <cstddef>
#include <cstdint>
#include <vector>

namespace splicer::xz {

class Lzma2Decoder {
public:
    bool Init(uint32_t dict_size);
    void ResetDictionary();
    void ResetStateAndProps(uint8_t prop_byte, bool reset_probs_only);

    // Decodes a complete LZMA compressed chunk of size `comp_len` producing `uncomp_len` bytes.
    bool DecodeCompressedChunk(
        const uint8_t* comp_data,
        size_t comp_len,
        size_t uncomp_len,
        std::vector<uint8_t>& out_chunk);

    bool AppendUncompressedChunk(
        const uint8_t* raw_data,
        size_t len,
        bool reset_dict,
        std::vector<uint8_t>& out_chunk);

private:
    struct LenDecoder {
        uint16_t choice = 1024;
        uint16_t choice2 = 1024;
        uint16_t low[16][8]{};
        uint16_t mid[16][8]{};
        uint16_t high[256]{};
        void Reset();
    };

    struct RangeReader {
        const uint8_t* ptr = nullptr;
        const uint8_t* end = nullptr;
        uint32_t range = 0xFFFFFFFFU;
        uint32_t code = 0;
        bool corrupt = false;

        bool Init(const uint8_t* data, size_t len);
        void Normalize();
        uint32_t Bit(uint16_t& prob);
        uint32_t DirectBits(int count);
        uint32_t BitTree(uint16_t* probs, int bits);
        uint32_t ReverseBitTree(uint16_t* probs, int bits);
    };

    void ResetProbabilities();
    uint32_t DecodeLen(RangeReader& rc, LenDecoder& ld, uint32_t pos_state);
    uint8_t PeekDict(uint32_t dist) const;
    void PushDictByte(uint8_t b, std::vector<uint8_t>& out_chunk);

    std::vector<uint8_t> dict_;
    uint32_t dict_mask_ = 0;
    uint32_t dict_size_ = 4096U;
    uint32_t dict_pos_ = 0;
    uint64_t total_out_ = 0;

    uint32_t lc_ = 3;
    uint32_t lp_ = 0;
    uint32_t pb_ = 2;
    bool has_props_ = false;

    uint32_t state_ = 0;
    uint32_t rep_[4]{0, 0, 0, 0};

    uint16_t is_match_[12][16]{};
    uint16_t is_rep_[12]{};
    uint16_t is_rep0_[12]{};
    uint16_t is_rep1_[12]{};
    uint16_t is_rep2_[12]{};
    uint16_t is_rep0_long_[12][16]{};
    uint16_t pos_slot_[4][64]{};
    uint16_t pos_special_[115]{};
    uint16_t pos_align_[16]{};
    LenDecoder match_len_{};
    LenDecoder rep_len_{};
    std::vector<uint16_t> lit_probs_;
};

} // namespace splicer::xz
