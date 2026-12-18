#include "common/xz_unpack.hpp"
#include "common/xz_bcj.hpp"
#include "common/xz_lzma2.hpp"

#include <cstdio>
#include <cstring>
#include <vector>

namespace splicer::xz {

namespace {

constexpr uint8_t kXzMagic[6] = {0xFD, 0x37, 0x7A, 0x58, 0x5A, 0x00};
constexpr uint64_t kMaxOutputBytes = 256ULL * 1024ULL * 1024ULL;
constexpr uint32_t kCheckSizes[16] = {0, 4, 4, 4, 8, 8, 8, 16, 16, 16, 32, 32, 32, 64, 64, 64};

bool ReadExact(FILE* f, uint8_t* dst, size_t n) {
    return n == 0 || std::fread(dst, 1U, n, f) == n;
}

bool SkipBytes(FILE* f, uint64_t n) {
    uint8_t scratch[256];
    while (n > 0) {
        const size_t chunk = (n > sizeof(scratch)) ? sizeof(scratch) : static_cast<size_t>(n);
        if (!ReadExact(f, scratch, chunk)) return false;
        n -= chunk;
    }
    return true;
}

bool ReadVarInt(const uint8_t* buf, size_t len, size_t& off, uint64_t& out) {
    out = 0;
    for (int i = 0; i < 9; ++i) {
        if (off >= len) return false;
        const uint8_t b = buf[off++];
        out |= static_cast<uint64_t>(b & 0x7FU) << (i * 7);
        if ((b & 0x80U) == 0U) return i == 0 || b != 0U;
    }
    return false;
}

bool ReadFileVarInt(FILE* f, uint64_t& out) {
    out = 0;
    for (int i = 0; i < 9; ++i) {
        uint8_t b = 0;
        if (!ReadExact(f, &b, 1U)) return false;
        out |= static_cast<uint64_t>(b & 0x7FU) << (i * 7);
        if ((b & 0x80U) == 0U) return i == 0 || b != 0U;
    }
    return false;
}

uint32_t DecodeDictSize(uint8_t prop) {
    if (prop > 40U) return 0U;
    if (prop == 40U) return 128U * 1024U * 1024U;
    const uint32_t base = 2U | (prop & 1U);
    return base << (prop / 2U + 11U);
}

bool WriteAll(FILE* out, const std::vector<uint8_t>& data) {
    return data.empty() || std::fwrite(data.data(), 1U, data.size(), out) == data.size();
}

XzUnpackResult FailAndRemove(FILE* in, FILE* out, const std::string& dst, const std::string& msg) {
    if (in) std::fclose(in);
    if (out) std::fclose(out);
    std::remove(dst.c_str());
    return {false, 0, msg};
}

} // namespace

XzUnpackResult UnpackXzFile(const std::string& src_path, const std::string& dst_path) {
    FILE* in = std::fopen(src_path.c_str(), "rb");
    if (!in) return {false, 0, "Cannot open source .xz file"};
    FILE* out = std::fopen(dst_path.c_str(), "wb");
    if (!out) {
        std::fclose(in);
        return {false, 0, "Cannot create output binary file"};
    }

    uint8_t hdr[12];
    if (!ReadExact(in, hdr, 12U) || std::memcmp(hdr, kXzMagic, 6U) != 0) {
        return FailAndRemove(in, out, dst_path, "Invalid XZ stream magic");
    }
    if (hdr[6] != 0x00U || (hdr[7] & 0xF0U) != 0x00U) {
        return FailAndRemove(in, out, dst_path, "Unsupported XZ stream flags");
    }
    const uint32_t check_size = kCheckSizes[hdr[7] & 0x0FU];

    uint64_t total_written = 0;
    std::vector<uint8_t> chunk_buf;
    std::vector<uint8_t> comp_buf;
    std::vector<uint8_t> filtered_buf;

    while (true) {
        uint8_t hdr_size_byte = 0;
        if (!ReadExact(in, &hdr_size_byte, 1U)) {
            return FailAndRemove(in, out, dst_path, "Unexpected EOF reading block header");
        }
        if (hdr_size_byte == 0x00U) break; // Index marker

        const size_t block_hdr_size = (static_cast<size_t>(hdr_size_byte) + 1U) * 4U;
        if (block_hdr_size < 8U || block_hdr_size > 1024U) {
            return FailAndRemove(in, out, dst_path, "Invalid XZ block header size");
        }
        std::vector<uint8_t> bh(block_hdr_size - 1U);
        if (!ReadExact(in, bh.data(), bh.size())) {
            return FailAndRemove(in, out, dst_path, "Truncated XZ block header");
        }

        const size_t body_len = bh.size() - 4U; // exclude 4-byte CRC32
        size_t off = 0;
        const uint8_t bflags = bh[off++];
        const int num_filters = (bflags & 0x03U) + 1;
        if (num_filters > 2) {
            return FailAndRemove(in, out, dst_path, "Unsupported XZ filter count");
        }
        uint64_t dummy = 0;
        if ((bflags & 0x40U) != 0U && !ReadVarInt(bh.data(), body_len, off, dummy)) {
            return FailAndRemove(in, out, dst_path, "Bad compressed size in XZ block");
        }
        if ((bflags & 0x80U) != 0U && !ReadVarInt(bh.data(), body_len, off, dummy)) {
            return FailAndRemove(in, out, dst_path, "Bad uncompressed size in XZ block");
        }

        BcjKind bcj_kind = BcjKind::None;
        uint32_t bcj_start = 0U;
        uint32_t dict_size = 0U;
        bool has_lzma2 = false;

        for (int f = 0; f < num_filters; ++f) {
            uint64_t fid = 0, psize = 0;
            if (!ReadVarInt(bh.data(), body_len, off, fid) ||
                !ReadVarInt(bh.data(), body_len, off, psize) ||
                psize > body_len - off) {
                return FailAndRemove(in, out, dst_path, "Malformed XZ filter entry");
            }
            if (fid == 0x21U) {
                if (psize != 1U) return FailAndRemove(in, out, dst_path, "Bad LZMA2 properties size");
                dict_size = DecodeDictSize(bh[off]);
                has_lzma2 = (dict_size > 0U);
            } else if (fid == 0x04U || fid == 0x07U || fid == 0x0AU) {
                if (f != 0 || (psize != 0U && psize != 4U)) {
                    return FailAndRemove(in, out, dst_path, "Unsupported BCJ filter placement");
                }
                bcj_kind = static_cast<BcjKind>(fid);
                if (psize == 4U) {
                    bcj_start = static_cast<uint32_t>(bh[off]) |
                                (static_cast<uint32_t>(bh[off + 1U]) << 8U) |
                                (static_cast<uint32_t>(bh[off + 2U]) << 16U) |
                                (static_cast<uint32_t>(bh[off + 3U]) << 24U);
                }
            } else {
                return FailAndRemove(in, out, dst_path, "Unsupported XZ filter ID");
            }
            off += static_cast<size_t>(psize);
        }
        if (!has_lzma2) return FailAndRemove(in, out, dst_path, "XZ block missing LZMA2 filter");

        Lzma2Decoder dec;
        if (!dec.Init(dict_size)) {
            return FailAndRemove(in, out, dst_path, "Out of memory initializing LZMA2 dictionary");
        }
        BcjState bcj;
        bcj.Reset(bcj_kind, bcj_start);

        uint64_t block_comp_bytes = 0;
        while (true) {
            uint8_t ctrl = 0;
            if (!ReadExact(in, &ctrl, 1U)) {
                return FailAndRemove(in, out, dst_path, "Unexpected EOF in LZMA2 stream");
            }
            ++block_comp_bytes;
            if (ctrl == 0x00U) break;

            if (ctrl == 0x01U || ctrl == 0x02U) {
                uint8_t sz[2];
                if (!ReadExact(in, sz, 2U)) return FailAndRemove(in, out, dst_path, "Truncated uncompressed LZMA2 chunk");
                const size_t ulen = ((static_cast<size_t>(sz[0]) << 8U) | sz[1]) + 1U;
                comp_buf.resize(ulen);
                if (!ReadExact(in, comp_buf.data(), ulen)) return FailAndRemove(in, out, dst_path, "Truncated raw LZMA2 payload");
                block_comp_bytes += 2U + ulen;
                dec.AppendUncompressedChunk(comp_buf.data(), ulen, ctrl == 0x01U, chunk_buf);
            } else if ((ctrl & 0x80U) != 0U) {
                uint8_t sh[4];
                if (!ReadExact(in, sh, 4U)) return FailAndRemove(in, out, dst_path, "Truncated LZMA2 chunk header");
                block_comp_bytes += 4U;
                const size_t ulen = ((static_cast<size_t>(ctrl & 0x1FU) << 16U) | (static_cast<size_t>(sh[0]) << 8U) | sh[1]) + 1U;
                const size_t clen = ((static_cast<size_t>(sh[2]) << 8U) | sh[3]) + 1U;
                const uint32_t reset_mode = (ctrl >> 5U) & 0x03U;
                if (reset_mode == 3U) dec.ResetDictionary();
                if (reset_mode >= 2U) {
                    uint8_t prop = 0;
                    if (!ReadExact(in, &prop, 1U)) return FailAndRemove(in, out, dst_path, "Missing LZMA2 prop byte");
                    ++block_comp_bytes;
                    dec.ResetStateAndProps(prop, false);
                } else if (reset_mode == 1U) {
                    dec.ResetStateAndProps(0U, true);
                }
                comp_buf.resize(clen);
                if (!ReadExact(in, comp_buf.data(), clen)) return FailAndRemove(in, out, dst_path, "Truncated LZMA2 payload");
                block_comp_bytes += clen;
                if (!dec.DecodeCompressedChunk(comp_buf.data(), clen, ulen, chunk_buf)) {
                    return FailAndRemove(in, out, dst_path, "Corrupt LZMA2 chunk");
                }
            } else {
                return FailAndRemove(in, out, dst_path, "Invalid LZMA2 control byte");
            }

            bcj.FilterChunk(chunk_buf.data(), chunk_buf.size(), false, filtered_buf);
            if (!WriteAll(out, filtered_buf)) return FailAndRemove(in, out, dst_path, "Failed writing unpacked output");
            total_written += filtered_buf.size();
            if (total_written > kMaxOutputBytes) {
                return FailAndRemove(in, out, dst_path, "Unpacked archive exceeds 256 MiB limit");
            }
        }

        bcj.FilterChunk(nullptr, 0U, true, filtered_buf);
        if (!WriteAll(out, filtered_buf)) return FailAndRemove(in, out, dst_path, "Failed flushing BCJ tail");
        total_written += filtered_buf.size();
        if (total_written > kMaxOutputBytes) {
            return FailAndRemove(in, out, dst_path, "Unpacked archive exceeds 256 MiB limit");
        }

        const uint64_t pad = (4U - (block_comp_bytes & 3U)) & 3U;
        if (!SkipBytes(in, pad + check_size)) {
            return FailAndRemove(in, out, dst_path, "Truncated XZ block check");
        }
    }

    uint64_t rec_count = 0;
    if (!ReadFileVarInt(in, rec_count)) return FailAndRemove(in, out, dst_path, "Invalid XZ index");
    for (uint64_t i = 0; i < rec_count; ++i) {
        uint64_t u1 = 0, u2 = 0;
        if (!ReadFileVarInt(in, u1) || !ReadFileVarInt(in, u2)) {
            return FailAndRemove(in, out, dst_path, "Truncated XZ index record");
        }
    }

    std::fclose(out);
    std::fclose(in);
    return {true, total_written, ""};
}

} // namespace splicer::xz
