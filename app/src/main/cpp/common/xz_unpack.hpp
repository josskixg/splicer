#pragma once

#include <cstdint>
#include <string>

namespace splicer::xz {

struct XzUnpackResult {
    bool ok = false;
    uint64_t bytes_out = 0;
    std::string error;
};

XzUnpackResult UnpackXzFile(const std::string& src_path, const std::string& dst_path);

} // namespace splicer::xz
