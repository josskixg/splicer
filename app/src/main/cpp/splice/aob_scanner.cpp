#include "splice/aob_scanner.hpp"

#include <array>
#include <chrono>
#include <cstring>
#include <sstream>

#include "common/hex_json.hpp"

namespace splicer {

std::optional<CompiledAob> CompileAobPattern(std::string_view pattern) {
    CompiledAob out;
    size_t i = 0;
    while (i < pattern.size()) {
        while (i < pattern.size() && (pattern[i] == ' ' || pattern[i] == '\t' ||
                                      pattern[i] == '\r' || pattern[i] == '\n')) {
            ++i;
        }
        if (i >= pattern.size()) break;

        size_t start = i;
        while (i < pattern.size() && pattern[i] != ' ' && pattern[i] != '\t' &&
               pattern[i] != '\r' && pattern[i] != '\n') {
            ++i;
        }
        std::string_view tok = pattern.substr(start, i - start);
        if (tok == "?" || tok == "??") {
            out.bytes.push_back(0x00);
            out.masks.push_back(0x00);
            if (!out.normalized.empty()) out.normalized.push_back(' ');
            out.normalized += "??";
            continue;
        }
        if (tok.size() != 2) return std::nullopt;

        uint8_t b = 0;
        uint8_t m = 0;
        if (tok[0] != '?') {
            int hi = HexNibble(tok[0]);
            if (hi < 0) return std::nullopt;
            b |= static_cast<uint8_t>(hi << 4);
            m |= 0xF0;
        }
        if (tok[1] != '?') {
            int lo = HexNibble(tok[1]);
            if (lo < 0) return std::nullopt;
            b |= static_cast<uint8_t>(lo);
            m |= 0x0F;
        }
        out.bytes.push_back(b);
        out.masks.push_back(m);
        if (!out.normalized.empty()) out.normalized.push_back(' ');
        out.normalized.push_back(tok[0] >= 'a' && tok[0] <= 'f'
                                     ? static_cast<char>(tok[0] - 'a' + 'A')
                                     : tok[0]);
        out.normalized.push_back(tok[1] >= 'a' && tok[1] <= 'f'
                                     ? static_cast<char>(tok[1] - 'a' + 'A')
                                     : tok[1]);
    }
    if (out.bytes.empty()) return std::nullopt;
    return out;
}

std::vector<size_t> ScanAob(
    std::span<const uint8_t> buffer,
    const CompiledAob& compiled,
    size_t max_hits) {
    std::vector<size_t> hits;
    const size_t pat_len = compiled.bytes.size();
    if (pat_len == 0 || buffer.size() < pat_len || max_hits == 0) return hits;

    const size_t limit = buffer.size() - pat_len;
    for (size_t pos = 0; pos <= limit; ++pos) {
        bool match = true;
        for (size_t j = 0; j < pat_len; ++j) {
            if ((buffer[pos + j] & compiled.masks[j]) !=
                (compiled.bytes[j] & compiled.masks[j])) {
                match = false;
                break;
            }
        }
        if (match) {
            hits.push_back(pos);
            if (hits.size() >= max_hits) break;
        }
    }
    return hits;
}

std::string RunAobBenchmarkJson(std::string_view custom_pattern) {
    std::vector<uint8_t> arena(4096, 0x90);
    static constexpr std::array<uint8_t, 12> kSigArm64Prologue = {
        0xFD, 0x7B, 0xBF, 0xA9, 0xFD, 0x03, 0x00, 0x91, 0xE0, 0x07, 0x00, 0xF9
    };
    std::memcpy(arena.data() + 0x180, kSigArm64Prologue.data(), kSigArm64Prologue.size());
    std::memcpy(arena.data() + 0x9C0, kSigArm64Prologue.data(), kSigArm64Prologue.size());
    arena[0x9C9] = 0x0F; // slight immediate drift at wildcard slot 9

    const std::string_view query =
        custom_pattern.empty() ? "FD 7B ?? A9 FD 03 00 91 ?? ?? 00 F9" : custom_pattern;

    const auto t0 = std::chrono::steady_clock::now();
    auto compiled = CompileAobPattern(query);
    if (!compiled) {
        return std::string("{\"ok\":false,\"error\":\"Invalid IDA AOB pattern syntax: ") +
               JsonEscape(query) + "\"}";
    }

    auto hits = ScanAob(arena, *compiled, 32);
    const auto t1 = std::chrono::steady_clock::now();
    const uint64_t us = static_cast<uint64_t>(
        std::chrono::duration_cast<std::chrono::microseconds>(t1 - t0).count());

    std::ostringstream oss;
    oss << "{\"ok\":true,\"pattern\":\"" << JsonEscape(compiled->normalized)
        << "\",\"arenaBytes\":" << arena.size()
        << ",\"elapsedUs\":" << us
        << ",\"hitCount\":" << hits.size()
        << ",\"offsets\":[";
    for (size_t i = 0; i < hits.size(); ++i) {
        if (i > 0) oss << ',';
        oss << '"' << PtrToHex(hits[i]) << '"';
    }
    oss << "]}";
    return oss.str();
}

} // namespace splicer
