#pragma once

#include <cstddef>
#include <cstdint>
#include <optional>
#include <span>
#include <string>
#include <string_view>
#include <vector>

namespace splicer {

struct CompiledAob {
    std::vector<uint8_t> bytes;
    std::vector<uint8_t> masks;
    std::string normalized;
};

std::optional<CompiledAob> CompileAobPattern(std::string_view pattern);

std::vector<size_t> ScanAob(
    std::span<const uint8_t> buffer,
    const CompiledAob& compiled,
    size_t max_hits = 64);

std::string RunAobBenchmarkJson(std::string_view custom_pattern);

} // namespace splicer
