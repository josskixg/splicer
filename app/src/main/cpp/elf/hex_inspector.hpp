#pragma once

#include <cstddef>
#include <cstdint>
#include <string>
#include <string_view>

namespace splicer {

/**
 * Reads a bounded window (16..512 bytes) from `path` at `offset` and returns
 * classic 16-byte hex/ASCII dump lines plus a little-endian multi-type inspector.
 */
std::string DumpFileHexJson(
    std::string_view path,
    uint64_t offset,
    size_t length = 256);

uint64_t ParseHexOrDecimalOffset(std::string_view text);

} // namespace splicer
