#include "system/proc_maps.hpp"

#include <algorithm>
#include <array>
#include <fstream>
#include <sstream>
#include <unordered_map>

#include "common/hex_json.hpp"
#include "splice/splice_engine.hpp"

#if defined(__unix__) || defined(__ANDROID__)
#include <unistd.h>
#endif

namespace splicer {

std::optional<ProcMapEntry> ParseProcMapsLine(std::string_view line) {
    if (line.empty()) return std::nullopt;
    size_t dash = line.find('-');
    if (dash == std::string_view::npos || dash == 0) return std::nullopt;
    size_t sp1 = line.find(' ', dash + 1);
    if (sp1 == std::string_view::npos) return std::nullopt;

    auto parse_hex = [](std::string_view sv, uint64_t& out) -> bool {
        if (sv.empty()) return false;
        uint64_t val = 0;
        for (char c : sv) {
            int nib = HexNibble(c);
            if (nib < 0) return false;
            val = (val << 4) | static_cast<uint64_t>(nib);
        }
        out = val;
        return true;
    };

    uint64_t start = 0;
    uint64_t end = 0;
    if (!parse_hex(line.substr(0, dash), start)) return std::nullopt;
    if (!parse_hex(line.substr(dash + 1, sp1 - dash - 1), end) || end <= start) {
        return std::nullopt;
    }

    size_t sp2 = line.find(' ', sp1 + 1);
    if (sp2 == std::string_view::npos) return std::nullopt;
    std::string_view perms = line.substr(sp1 + 1, sp2 - sp1 - 1);
    if (perms.size() < 4) return std::nullopt;

    size_t sp3 = line.find(' ', sp2 + 1);
    if (sp3 == std::string_view::npos) return std::nullopt;
    uint64_t offset = 0;
    if (!parse_hex(line.substr(sp2 + 1, sp3 - sp2 - 1), offset)) return std::nullopt;

    size_t sp4 = line.find(' ', sp3 + 1);
    if (sp4 == std::string_view::npos) return std::nullopt;
    size_t sp5 = line.find(' ', sp4 + 1);

    std::string path;
    if (sp5 != std::string_view::npos) {
        size_t pstart = line.find_first_not_of(' ', sp5);
        if (pstart != std::string_view::npos) {
            std::string_view raw_path = line.substr(pstart);
            while (!raw_path.empty() &&
                   (raw_path.back() == '\r' || raw_path.back() == '\n' || raw_path.back() == ' ')) {
                raw_path.remove_suffix(1);
            }
            path.assign(raw_path.begin(), raw_path.end());
        }
    }

    ProcMapEntry entry;
    entry.start = static_cast<uintptr_t>(start);
    entry.end = static_cast<uintptr_t>(end);
    entry.offset = offset;
    entry.perms.assign(perms.begin(), perms.end());
    entry.path = std::move(path);
    entry.readable = perms[0] == 'r';
    entry.writable = perms[1] == 'w';
    entry.executable = perms[2] == 'x';
    return entry;
}

std::vector<ModuleSummary> SummarizeModulesFromMaps(
    std::string_view maps_content,
    bool probe_in_process_elf) {
    std::vector<ModuleSummary> ordered;
    std::unordered_map<std::string, size_t> index_by_path;

    size_t pos = 0;
    while (pos < maps_content.size()) {
        size_t nl = maps_content.find('\n', pos);
        std::string_view line = (nl == std::string_view::npos)
                                    ? maps_content.substr(pos)
                                    : maps_content.substr(pos, nl - pos);
        pos = (nl == std::string_view::npos) ? maps_content.size() : nl + 1;

        auto parsed = ParseProcMapsLine(line);
        if (!parsed || parsed->path.empty() || parsed->path[0] != '/') continue;
        if (parsed->path.find("/dev/") == 0) continue;

        auto it = index_by_path.find(parsed->path);
        if (it == index_by_path.end()) {
            ModuleSummary mod;
            mod.base = parsed->start;
            mod.end = parsed->end;
            mod.total_size = static_cast<size_t>(parsed->end - parsed->start);
            mod.segment_count = 1;
            mod.has_exec = parsed->executable;
            mod.path = parsed->path;

            if (probe_in_process_elf && parsed->readable &&
                (parsed->end - parsed->start) >= 16 && parsed->offset == 0) {
                const auto* hdr = reinterpret_cast<const uint8_t*>(parsed->start);
                if (hdr[0] == 0x7F && hdr[1] == 'E' && hdr[2] == 'L' && hdr[3] == 'F') {
                    mod.valid_elf = true;
                    mod.elf_bits = (hdr[4] == 2) ? 64 : ((hdr[4] == 1) ? 32 : 0);
                }
            }

            index_by_path.emplace(mod.path, ordered.size());
            ordered.push_back(std::move(mod));
        } else {
            ModuleSummary& mod = ordered[it->second];
            if (parsed->start < mod.base) mod.base = parsed->start;
            if (parsed->end > mod.end) mod.end = parsed->end;
            mod.total_size += static_cast<size_t>(parsed->end - parsed->start);
            mod.segment_count += 1;
            if (parsed->executable) mod.has_exec = true;
        }
    }
    return ordered;
}

std::vector<ModuleSummary> ListCurrentProcessModules(size_t max_entries) {
    std::ifstream ifs("/proc/self/maps");
    if (!ifs.is_open()) return {};
    std::ostringstream oss;
    oss << ifs.rdbuf();
    auto all = SummarizeModulesFromMaps(oss.str(), true);

    std::stable_sort(all.begin(), all.end(), [](const ModuleSummary& a, const ModuleSummary& b) {
        if (a.valid_elf != b.valid_elf) return a.valid_elf > b.valid_elf;
        return a.has_exec > b.has_exec;
    });
    if (all.size() > max_entries) {
        all.resize(max_entries);
    }
    return all;
}

EnvironmentStatus ProbeEnvironment() {
    EnvironmentStatus st;
    st.abi = CurrentAbiName();
#if defined(__unix__) || defined(__ANDROID__)
    st.pid = static_cast<int>(getpid());
    st.uid = static_cast<int>(getuid());
    long ps = sysconf(_SC_PAGESIZE);
    st.page_size = (ps > 0) ? static_cast<size_t>(ps) : 4096U;

    static constexpr std::array<const char*, 5> kSuCandidates = {
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "/debug_ramdisk/su",
        "/product/bin/su"
    };
    for (const char* p : kSuCandidates) {
        if (access(p, F_OK) == 0) {
            st.su_binary_found = true;
            st.su_path = p;
            break;
        }
    }
    st.kernel_node_found = (access("/dev/splicer", F_OK) == 0);
#endif
    auto mods = ListCurrentProcessModules(256);
    st.mapped_modules = mods.size();
    for (const auto& m : mods) {
        if (m.valid_elf) ++st.elf_modules;
    }
    auto [active, total] = SpliceLedger::Instance().Counts();
    st.active_splices = active;
    st.total_ledger_entries = total;
    return st;
}

std::string SerializeEnvironmentStatusJson() {
    const EnvironmentStatus s = ProbeEnvironment();
    std::ostringstream oss;
    oss << "{"
        << "\"pid\":" << s.pid << ','
        << "\"uid\":" << s.uid << ','
        << "\"pageSize\":" << s.page_size << ','
        << "\"abi\":\"" << JsonEscape(s.abi) << "\","
        << "\"suFound\":" << (s.su_binary_found ? "true" : "false") << ','
        << "\"suPath\":\"" << JsonEscape(s.su_path) << "\","
        << "\"kernelNodeFound\":" << (s.kernel_node_found ? "true" : "false") << ','
        << "\"mappedModules\":" << s.mapped_modules << ','
        << "\"elfModules\":" << s.elf_modules << ','
        << "\"activeSplices\":" << s.active_splices << ','
        << "\"ledgerEntries\":" << s.total_ledger_entries
        << "}";
    return oss.str();
}

std::string SerializeProcessModulesJson(size_t max_entries) {
    const auto mods = ListCurrentProcessModules(max_entries);
    std::ostringstream oss;
    oss << "[";
    for (size_t i = 0; i < mods.size(); ++i) {
        const auto& m = mods[i];
        if (i > 0) oss << ',';
        oss << "{"
            << "\"path\":\"" << JsonEscape(m.path) << "\","
            << "\"base\":\"" << PtrToHex(m.base) << "\","
            << "\"size\":" << m.total_size << ','
            << "\"segments\":" << m.segment_count << ','
            << "\"executable\":" << (m.has_exec ? "true" : "false") << ','
            << "\"validElf\":" << (m.valid_elf ? "true" : "false") << ','
            << "\"elfBits\":" << m.elf_bits
            << "}";
    }
    oss << "]";
    return oss.str();
}

} // namespace splicer
