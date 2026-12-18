#include "mcp/mcp_tools_elf.hpp"

#include "elf/elf_analyzer.hpp"
#include "elf/hex_inspector.hpp"
#include "mcp/mcp_protocol.hpp"

namespace splicer {

namespace {

std::string HandleAnalyzeElf(std::string_view params) {
    const std::string path = ExtractJsonStringField(params, "path");
    if (path.empty()) return "{\"ok\":false,\"error\":\"path is required\"}";
    return AnalyzeElfFileJson(path);
}

std::string HandleElfSymbols(std::string_view params) {
    const std::string path = ExtractJsonStringField(params, "path");
    if (path.empty()) return "{\"ok\":false,\"error\":\"path is required\"}";
    const std::string filter = ExtractJsonStringField(params, "filter");
    return ListElfSymbolsJson(path, filter, 80);
}

std::string HandleElfStrings(std::string_view params) {
    const std::string path = ExtractJsonStringField(params, "path");
    if (path.empty()) return "{\"ok\":false,\"error\":\"path is required\"}";
    const std::string filter = ExtractJsonStringField(params, "filter");
    return ExtractElfStringsJson(path, filter, 5, 80);
}

std::string HandleHexDump(std::string_view params) {
    const std::string path = ExtractJsonStringField(params, "path");
    if (path.empty()) return "{\"ok\":false,\"error\":\"path is required\"}";
    const std::string off_str = ExtractJsonStringField(params, "offsetHex");
    return DumpFileHexJson(path, ParseHexOrDecimalOffset(off_str), 256);
}

} // namespace

void RegisterElfMcpTools(McpToolRegistry& registry) {
    registry.Register({
        "splicer_analyze_elf",
        "Inspect ELF64/32 headers, security flags (PIE/RELRO/NX/Canary), DT_NEEDED, and symbol counts.",
        "{\"type\":\"object\",\"properties\":{\"path\":{\"type\":\"string\"}}}",
        &HandleAnalyzeElf
    });
    registry.Register({
        "splicer_elf_symbols",
        "List and filter .dynsym/.symtab EXPORT & IMPORT symbols with RVAs from an ELF file.",
        "{\"type\":\"object\",\"properties\":{\"path\":{\"type\":\"string\"},\"filter\":{\"type\":\"string\"}}}",
        &HandleElfSymbols
    });
    registry.Register({
        "splicer_elf_strings",
        "Extract printable ASCII strings and file offsets from an ELF binary.",
        "{\"type\":\"object\",\"properties\":{\"path\":{\"type\":\"string\"},\"filter\":{\"type\":\"string\"}}}",
        &HandleElfStrings
    });
    registry.Register({
        "splicer_hex_dump",
        "Dump 256 bytes of hex/ASCII and decode little-endian values at offsetHex.",
        "{\"type\":\"object\",\"properties\":{\"path\":{\"type\":\"string\"},\"offsetHex\":{\"type\":\"string\"}}}",
        &HandleHexDump
    });
}

} // namespace splicer
