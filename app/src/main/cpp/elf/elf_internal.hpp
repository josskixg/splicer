#pragma once

#include <cstddef>
#include <cstdint>
#include <string>
#include <string_view>
#include <vector>

#if defined(__unix__) || defined(__ANDROID__)
#include <elf.h>
#endif

namespace splicer::elf_detail {

inline bool InBounds(uint64_t offset, uint64_t size, size_t total) {
    return offset <= total && size <= (total - offset);
}

bool ContainsCaseInsensitive(std::string_view haystack, std::string_view needle);
std::string ReadCStringBounded(const uint8_t* base, size_t total, uint64_t off, size_t max_len = 256);

class MappedFile {
public:
    explicit MappedFile(std::string_view path);
    ~MappedFile();

    MappedFile(const MappedFile&) = delete;
    MappedFile& operator=(const MappedFile&) = delete;

    bool Valid() const;
    const uint8_t* Data() const { return data_; }
    size_t Size() const { return size_; }

private:
    int fd_ = -1;
    const uint8_t* data_ = nullptr;
    size_t size_ = 0;
};

struct LoadSegment {
    uint64_t vaddr = 0;
    uint64_t offset = 0;
    uint64_t filesz = 0;
    uint64_t memsz = 0;
    bool exec = false;
};

struct ParsedHeader {
    bool ok = false;
    bool is64 = false;
    uint16_t type = 0;
    uint16_t machine = 0;
    uint64_t entry = 0;
    uint64_t phoff = 0;
    uint16_t phentsize = 0;
    uint16_t phnum = 0;
    uint64_t shoff = 0;
    uint16_t shentsize = 0;
    uint16_t shnum = 0;
};

struct SymEntry {
    std::string name;
    uint64_t rva = 0;
    uint64_t size = 0;
    std::string kind;
    std::string direction;
};

ParsedHeader ParseElfHeader(const uint8_t* d, size_t sz);
std::vector<LoadSegment> ReadLoadSegments(
    const uint8_t* d,
    size_t sz,
    const ParsedHeader& h,
    bool& has_relro,
    bool& nx_stack,
    uint64_t& dyn_off,
    uint64_t& dyn_sz);
uint64_t VaToFileOffset(const std::vector<LoadSegment>& segs, uint64_t va);
uint64_t FileOffsetToVa(const std::vector<LoadSegment>& segs, uint64_t off);
std::vector<SymEntry> CollectSymbols(const uint8_t* d, size_t sz, const ParsedHeader& h);

} // namespace splicer::elf_detail
