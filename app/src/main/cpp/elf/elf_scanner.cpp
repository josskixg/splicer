#include "elf/elf_analyzer.hpp"
#include "elf/elf_internal.hpp"

#include <algorithm>
#include <cstring>
#include <sstream>
#include <vector>

#include "common/hex_json.hpp"
#include "splice/aob_scanner.hpp"

#if defined(__unix__) || defined(__ANDROID__)
#include <elf.h>
#endif

namespace splicer::elf_detail {

std::vector<SymEntry> CollectSymbols(const uint8_t* d, size_t sz, const ParsedHeader& h) {
    std::vector<SymEntry> out;
#if defined(__unix__) || defined(__ANDROID__)
    auto parse_table = [&](uint64_t sym_off, uint64_t sym_sz, uint64_t entsize, uint32_t str_idx) {
        if (str_idx >= h.shnum || entsize == 0) return;
        uint64_t str_sh_off = h.shoff + static_cast<uint64_t>(str_idx) * h.shentsize;
        uint64_t str_off = 0, str_sz = 0;
        if (h.is64 && InBounds(str_sh_off, sizeof(Elf64_Shdr), sz)) {
            Elf64_Shdr sh{};
            std::memcpy(&sh, d + str_sh_off, sizeof(sh));
            str_off = sh.sh_offset; str_sz = sh.sh_size;
        } else if (!h.is64 && InBounds(str_sh_off, sizeof(Elf32_Shdr), sz)) {
            Elf32_Shdr sh{};
            std::memcpy(&sh, d + str_sh_off, sizeof(sh));
            str_off = sh.sh_offset; str_sz = sh.sh_size;
        }
        if (!InBounds(str_off, str_sz, sz) || !InBounds(sym_off, sym_sz, sz)) return;
        size_t count = std::min<size_t>(static_cast<size_t>(sym_sz / entsize), 12000U);
        for (size_t i = 0; i < count; ++i) {
            uint64_t eoff = sym_off + i * entsize;
            uint32_t st_name = 0;
            uint8_t st_info = 0;
            uint16_t st_shndx = 0;
            uint64_t st_value = 0, st_size = 0;
            if (h.is64 && InBounds(eoff, sizeof(Elf64_Sym), sz)) {
                Elf64_Sym s{};
                std::memcpy(&s, d + eoff, sizeof(s));
                st_name = s.st_name; st_info = s.st_info; st_shndx = s.st_shndx;
                st_value = s.st_value; st_size = s.st_size;
            } else if (!h.is64 && InBounds(eoff, sizeof(Elf32_Sym), sz)) {
                Elf32_Sym s{};
                std::memcpy(&s, d + eoff, sizeof(s));
                st_name = s.st_name; st_info = s.st_info; st_shndx = s.st_shndx;
                st_value = s.st_value; st_size = s.st_size;
            } else {
                continue;
            }
            if (st_name == 0 || st_name >= str_sz) continue;
            std::string name = ReadCStringBounded(d, str_off + str_sz, str_off + st_name);
            if (name.empty()) continue;
            uint8_t type = ELF64_ST_TYPE(st_info);
            std::string kind = (type == STT_FUNC) ? "FUNC" : ((type == STT_OBJECT) ? "OBJECT" : "OTHER");
            std::string dir = (st_shndx == SHN_UNDEF) ? "IMPORT" : "EXPORT";
            out.push_back({std::move(name), st_value, st_size, std::move(kind), std::move(dir)});
        }
    };

    for (uint16_t i = 0; i < h.shnum; ++i) {
        uint64_t sh_off = h.shoff + static_cast<uint64_t>(i) * h.shentsize;
        if (h.is64 && InBounds(sh_off, sizeof(Elf64_Shdr), sz)) {
            Elf64_Shdr sh{};
            std::memcpy(&sh, d + sh_off, sizeof(sh));
            if (sh.sh_type == SHT_DYNSYM || sh.sh_type == SHT_SYMTAB) {
                parse_table(sh.sh_offset, sh.sh_size, sh.sh_entsize, sh.sh_link);
            }
        } else if (!h.is64 && InBounds(sh_off, sizeof(Elf32_Shdr), sz)) {
            Elf32_Shdr sh{};
            std::memcpy(&sh, d + sh_off, sizeof(sh));
            if (sh.sh_type == SHT_DYNSYM || sh.sh_type == SHT_SYMTAB) {
                parse_table(sh.sh_offset, sh.sh_size, sh.sh_entsize, sh.sh_link);
            }
        }
    }
#else
    (void)d; (void)sz; (void)h;
#endif
    return out;
}

} // namespace splicer::elf_detail

namespace splicer {

std::string ListElfSymbolsJson(std::string_view path, std::string_view filter, size_t max_results) {
#if defined(__unix__) || defined(__ANDROID__)
    using namespace elf_detail;
    MappedFile mf(path);
    if (!mf.Valid()) return "[]";
    const ParsedHeader h = ParseElfHeader(mf.Data(), mf.Size());
    if (!h.ok) return "[]";
    auto syms = CollectSymbols(mf.Data(), mf.Size(), h);
    std::stable_sort(syms.begin(), syms.end(), [](const SymEntry& a, const SymEntry& b) {
        if (a.direction != b.direction) return a.direction == "EXPORT";
        return (a.kind == "FUNC") > (b.kind == "FUNC");
    });
    std::ostringstream oss;
    oss << "[";
    size_t emitted = 0;
    for (const auto& s : syms) {
        if (!ContainsCaseInsensitive(s.name, filter)) continue;
        if (emitted > 0) oss << ',';
        oss << "{\"name\":\"" << JsonEscape(s.name) << "\","
            << "\"rva\":\"" << PtrToHex(static_cast<uintptr_t>(s.rva)) << "\","
            << "\"size\":" << s.size << ",\"kind\":\"" << s.kind << "\","
            << "\"direction\":\"" << s.direction << "\"}";
        if (++emitted >= max_results) break;
    }
    oss << "]";
    return oss.str();
#else
    (void)path; (void)filter; (void)max_results;
    return "[]";
#endif
}

std::string ExtractElfStringsJson(std::string_view path, std::string_view filter, size_t min_len, size_t max_results) {
#if defined(__unix__) || defined(__ANDROID__)
    using namespace elf_detail;
    MappedFile mf(path);
    if (!mf.Valid()) return "[]";
    const uint8_t* d = mf.Data();
    const size_t sz = std::min<size_t>(mf.Size(), 16U * 1024U * 1024U);
    std::ostringstream oss;
    oss << "[";
    size_t emitted = 0, run_start = 0;
    std::string run;
    for (size_t i = 0; i <= sz && emitted < max_results; ++i) {
        unsigned char c = (i < sz) ? d[i] : 0;
        if (c >= 0x20 && c <= 0x7E) {
            if (run.empty()) run_start = i;
            if (run.size() < 200) run.push_back(static_cast<char>(c));
        } else {
            if (run.size() >= min_len && ContainsCaseInsensitive(run, filter)) {
                if (emitted > 0) oss << ',';
                oss << "{\"offset\":\"" << PtrToHex(static_cast<uintptr_t>(run_start))
                    << "\",\"value\":\"" << JsonEscape(run) << "\"}";
                ++emitted;
            }
            run.clear();
        }
    }
    oss << "]";
    return oss.str();
#else
    (void)path; (void)filter; (void)min_len; (void)max_results;
    return "[]";
#endif
}

std::string ScanElfAobJson(std::string_view path, std::string_view pattern, size_t max_hits) {
    auto compiled = CompileAobPattern(pattern);
    if (!compiled) return "{\"ok\":false,\"error\":\"invalid AOB pattern syntax\"}";
#if defined(__unix__) || defined(__ANDROID__)
    using namespace elf_detail;
    MappedFile mf(path);
    if (!mf.Valid()) return "{\"ok\":false,\"error\":\"cannot open ELF file\"}";
    const ParsedHeader h = ParseElfHeader(mf.Data(), mf.Size());
    bool relro = false, nx = true;
    uint64_t dyn_off = 0, dyn_sz = 0;
    auto segs = h.ok ? ReadLoadSegments(mf.Data(), mf.Size(), h, relro, nx, dyn_off, dyn_sz) : std::vector<LoadSegment>{};

    std::vector<std::pair<uint64_t, uint64_t>> hits;
    const size_t scan_limit = std::min<size_t>(mf.Size(), 32U * 1024U * 1024U);
    auto found = ScanAob(std::span<const uint8_t>(mf.Data(), scan_limit), *compiled, max_hits);
    for (size_t foff : found) {
        hits.emplace_back(foff, FileOffsetToVa(segs, foff));
    }

    std::ostringstream oss;
    oss << "{\"ok\":true,\"pattern\":\"" << JsonEscape(compiled->normalized) << "\","
        << "\"fileBytes\":" << scan_limit << ",\"hitCount\":" << hits.size() << ",\"hits\":[";
    for (size_t i = 0; i < hits.size(); ++i) {
        if (i > 0) oss << ',';
        oss << "{\"fileOffset\":\"" << PtrToHex(static_cast<uintptr_t>(hits[i].first))
            << "\",\"rva\":\"" << PtrToHex(static_cast<uintptr_t>(hits[i].second)) << "\"}";
    }
    oss << "]}";
    return oss.str();
#else
    (void)path; (void)max_hits;
    return "{\"ok\":false,\"error\":\"ELF AOB scan requires Linux/Android\"}";
#endif
}

} // namespace splicer
