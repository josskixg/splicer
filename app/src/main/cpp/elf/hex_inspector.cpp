#include "elf/hex_inspector.hpp"

#include <algorithm>
#include <cctype>
#include <cmath>
#include <cstring>
#include <iomanip>
#include <sstream>
#include <vector>

#include "common/hex_json.hpp"

#if defined(__unix__) || defined(__ANDROID__)
#include <fcntl.h>
#include <sys/stat.h>
#include <unistd.h>
#endif

namespace splicer {

uint64_t ParseHexOrDecimalOffset(std::string_view text) {
    while (!text.empty() && std::isspace(static_cast<unsigned char>(text.front()))) text.remove_prefix(1);
    while (!text.empty() && std::isspace(static_cast<unsigned char>(text.back()))) text.remove_suffix(1);
    if (text.empty()) return 0;

    bool is_hex = false;
    if (text.size() >= 2 && text[0] == '0' && (text[1] == 'x' || text[1] == 'X')) {
        is_hex = true;
        text.remove_prefix(2);
    } else {
        for (char c : text) {
            if ((c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F')) {
                is_hex = true;
                break;
            }
        }
    }

    uint64_t val = 0;
    for (char c : text) {
        if (is_hex) {
            int nib = HexNibble(c);
            if (nib < 0) break;
            val = (val << 4) | static_cast<uint64_t>(nib);
        } else if (std::isdigit(static_cast<unsigned char>(c))) {
            val = val * 10 + static_cast<uint64_t>(c - '0');
        } else {
            break;
        }
    }
    return val;
}

std::string DumpFileHexJson(std::string_view path, uint64_t offset, size_t length) {
    const size_t clamped = std::clamp<size_t>(length, 16U, 512U);
#if defined(__unix__) || defined(__ANDROID__)
    std::string p(path);
    int fd = open(p.c_str(), O_RDONLY | O_CLOEXEC);
    if (fd < 0) return "{\"ok\":false,\"error\":\"cannot open file for hex dump\"}";

    struct stat st{};
    uint64_t file_size = 0;
    if (fstat(fd, &st) == 0 && st.st_size >= 0) file_size = static_cast<uint64_t>(st.st_size);
    if (offset >= file_size && file_size > 0) {
        offset = (file_size > 16) ? (file_size - 16) & ~0xFULL : 0ULL;
    }

    std::vector<uint8_t> buf(clamped, 0);
    ssize_t got = pread(fd, buf.data(), clamped, static_cast<off_t>(offset));
    close(fd);
    if (got <= 0) return "{\"ok\":false,\"error\":\"eof or read failure\"}";

    const size_t n = static_cast<size_t>(got);
    std::ostringstream oss;
    oss << "{\"ok\":true,\"fileSize\":" << file_size
        << ",\"offset\":\"" << PtrToHex(static_cast<uintptr_t>(offset)) << "\","
        << "\"bytesRead\":" << n << ",\"lines\":[";

    for (size_t row = 0; row < n; row += 16) {
        if (row > 0) oss << ',';
        std::ostringstream line;
        line << std::hex << std::uppercase << std::setw(8) << std::setfill('0') << (offset + row) << "  ";
        for (size_t col = 0; col < 16; ++col) {
            if (col == 8) line << ' ';
            if (row + col < n) {
                line << std::setw(2) << static_cast<unsigned>(buf[row + col]) << ' ';
            } else {
                line << "   ";
            }
        }
        line << " |";
        for (size_t col = 0; col < 16 && row + col < n; ++col) {
            unsigned char c = buf[row + col];
            line << ((c >= 0x20 && c <= 0x7E) ? static_cast<char>(c) : '.');
        }
        line << '|';
        oss << "\"" << JsonEscape(line.str()) << "\"";
    }
    oss << "],\"inspector\":{";

    uint8_t pad[8]{};
    std::memcpy(pad, buf.data(), std::min<size_t>(n, 8U));
    uint8_t u8 = pad[0];
    uint16_t u16 = 0;
    int32_t i32 = 0;
    uint32_t u32 = 0;
    uint64_t u64 = 0;
    float f32 = 0.0f;
    double f64 = 0.0;
    std::memcpy(&u16, pad, sizeof(u16));
    std::memcpy(&i32, pad, sizeof(i32));
    std::memcpy(&u32, pad, sizeof(u32));
    std::memcpy(&u64, pad, sizeof(u64));
    std::memcpy(&f32, pad, sizeof(f32));
    std::memcpy(&f64, pad, sizeof(f64));
    if (!std::isfinite(f32)) f32 = 0.0f;
    if (!std::isfinite(f64)) f64 = 0.0;

    oss << "\"u8\":" << static_cast<unsigned>(u8) << ','
        << "\"u16\":" << u16 << ','
        << "\"i32\":" << i32 << ','
        << "\"u32\":" << u32 << ','
        << "\"u64Hex\":\"" << PtrToHex(static_cast<uintptr_t>(u64)) << "\","
        << "\"f32\":" << f32 << ','
        << "\"f64\":" << f64 << "}}";
    return oss.str();
#else
    (void)path; (void)offset; (void)clamped;
    return "{\"ok\":false,\"error\":\"hex dump requires Linux/Android\"}";
#endif
}

} // namespace splicer
