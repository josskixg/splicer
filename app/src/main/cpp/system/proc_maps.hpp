#pragma once

#include <cstddef>
#include <cstdint>
#include <optional>
#include <string>
#include <string_view>
#include <vector>

namespace splicer {

struct ProcMapEntry {
    uintptr_t start = 0;
    uintptr_t end = 0;
    uint64_t offset = 0;
    std::string perms;
    std::string path;
    bool readable = false;
    bool writable = false;
    bool executable = false;
};

struct ModuleSummary {
    uintptr_t base = 0;
    uintptr_t end = 0;
    size_t total_size = 0;
    size_t segment_count = 0;
    bool has_exec = false;
    bool valid_elf = false;
    int elf_bits = 0;
    std::string path;
};

struct EnvironmentStatus {
    int pid = 0;
    int uid = 0;
    size_t page_size = 4096;
    std::string abi;
    bool su_binary_found = false;
    std::string su_path;
    bool kernel_node_found = false;
    size_t mapped_modules = 0;
    size_t elf_modules = 0;
    size_t active_splices = 0;
    size_t total_ledger_entries = 0;
};

// Pure /proc/<pid>/maps parser & aggregator
std::optional<ProcMapEntry> ParseProcMapsLine(std::string_view line);
std::vector<ModuleSummary> SummarizeModulesFromMaps(
    std::string_view maps_content,
    bool probe_in_process_elf);

// Capability Probe & module enumerator
std::vector<ModuleSummary> ListCurrentProcessModules(size_t max_entries = 64);
EnvironmentStatus ProbeEnvironment();

// JSON serializers
std::string SerializeEnvironmentStatusJson();
std::string SerializeProcessModulesJson(size_t max_entries = 48);

} // namespace splicer
