#pragma once

#include <cstddef>
#include <string>
#include <string_view>

namespace splicer {

/**
 * Parses ELF64/ELF32 headers, PT_LOAD/PT_DYNAMIC segments, security hardening
 * (PIE, RELRO, NX Stack, Stack Canary), DT_NEEDED, DT_INIT_ARRAY count, and
 * .dynsym import/export counts on a read-only mapped file.
 */
std::string AnalyzeElfFileJson(std::string_view path);

/**
 * Lists .dynsym / .symtab symbols matching `filter` (case-insensitive) with RVA,
 * size, symbol kind, and IMPORT/EXPORT direction.
 */
std::string ListElfSymbolsJson(
    std::string_view path,
    std::string_view filter,
    size_t max_results = 80);

/**
 * Extracts printable ASCII strings (length >= min_len) matching `filter`.
 */
std::string ExtractElfStringsJson(
    std::string_view path,
    std::string_view filter,
    size_t min_len = 5,
    size_t max_results = 80);

/**
 * Scans executable PT_LOAD segments (or full mapped file fallback) using IDA
 * wildcard AOB syntax and maps file offsets back to ELF virtual addresses (RVA).
 */
std::string ScanElfAobJson(
    std::string_view path,
    std::string_view pattern,
    size_t max_hits = 32);

} // namespace splicer
