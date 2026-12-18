#include "elf/elf_analyzer.hpp"
#include "elf/elf_internal.hpp"

#include <algorithm>
#include <cctype>
#include <cstring>
#include <sstream>

#include "common/hex_json.hpp"

#if defined(__unix__) || defined(__ANDROID__)
#include <fcntl.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>
#endif

namespace splicer::elf_detail {

bool ContainsCaseInsensitive(std::string_view haystack, std::string_view needle) {
    if (needle.empty()) return true;
    if (haystack.size() < needle.size()) return false;
    for (size_t i = 0; i <= haystack.size() - needle.size(); ++i) {
        bool match = true;
        for (size_t j = 0; j < needle.size(); ++j) {
            if (std::tolower(static_cast<unsigned char>(haystack[i + j])) !=
                std::tolower(static_cast<unsigned char>(needle[j]))) {
                match = false;
                break;
            }
        }
        if (match) return true;
    }
    return false;
}

std::string ReadCStringBounded(const uint8_t* base, size_t total, uint64_t off, size_t max_len) {
    if (off >= total) return {};
    size_t limit = std::min(total - static_cast<size_t>(off), max_len);
    std::string out;
    for (size_t i = 0; i < limit; ++i) {
        char c = static_cast<char>(base[off + i]);
        if (c == '\0') break;
        out.push_back(c);
    }
    return out;
}

MappedFile::MappedFile(std::string_view path) {
#if defined(__unix__) || defined(__ANDROID__)
    std::string p(path);
    fd_ = open(p.c_str(), O_RDONLY | O_CLOEXEC);
    if (fd_ < 0) return;
    struct stat st{};
    if (fstat(fd_, &st) != 0 || st.st_size <= 0) return;
    size_ = static_cast<size_t>(st.st_size);
    void* m = mmap(nullptr, size_, PROT_READ, MAP_PRIVATE, fd_, 0);
    if (m != MAP_FAILED) data_ = static_cast<const uint8_t*>(m);
#else
    (void)path;
#endif
}

MappedFile::~MappedFile() {
#if defined(__unix__) || defined(__ANDROID__)
    if (data_) munmap(const_cast<uint8_t*>(data_), size_);
    if (fd_ >= 0) close(fd_);
#endif
}

bool MappedFile::Valid() const {
#if defined(__unix__) || defined(__ANDROID__)
    return data_ != nullptr && size_ >= sizeof(Elf32_Ehdr);
#else
    return false;
#endif
}

ParsedHeader ParseElfHeader(const uint8_t* d, size_t sz) {
    ParsedHeader h;
#if defined(__unix__) || defined(__ANDROID__)
    if (sz < 16 || d[0] != 0x7F || d[1] != 'E' || d[2] != 'L' || d[3] != 'F') return h;
    if (d[EI_DATA] != ELFDATA2LSB) return h;
    if (d[EI_CLASS] == ELFCLASS64 && sz >= sizeof(Elf64_Ehdr)) {
        Elf64_Ehdr eh{};
        std::memcpy(&eh, d, sizeof(eh));
        h = {true, true, eh.e_type, eh.e_machine, eh.e_entry, eh.e_phoff, eh.e_phentsize, eh.e_phnum, eh.e_shoff, eh.e_shentsize, eh.e_shnum};
    } else if (d[EI_CLASS] == ELFCLASS32 && sz >= sizeof(Elf32_Ehdr)) {
        Elf32_Ehdr eh{};
        std::memcpy(&eh, d, sizeof(eh));
        h = {true, false, eh.e_type, eh.e_machine, eh.e_entry, eh.e_phoff, eh.e_phentsize, eh.e_phnum, eh.e_shoff, eh.e_shentsize, eh.e_shnum};
    }
#else
    (void)d; (void)sz;
#endif
    return h;
}

std::vector<LoadSegment> ReadLoadSegments(
    const uint8_t* d, size_t sz, const ParsedHeader& h,
    bool& has_relro, bool& nx_stack, uint64_t& dyn_off, uint64_t& dyn_sz) {
    std::vector<LoadSegment> segs;
    has_relro = false;
    nx_stack = true;
    dyn_off = 0;
    dyn_sz = 0;
#if defined(__unix__) || defined(__ANDROID__)
    for (uint16_t i = 0; i < h.phnum; ++i) {
        uint64_t off = h.phoff + static_cast<uint64_t>(i) * h.phentsize;
        uint32_t p_type = 0, p_flags = 0;
        uint64_t p_offset = 0, p_vaddr = 0, p_filesz = 0, p_memsz = 0;
        if (h.is64 && InBounds(off, sizeof(Elf64_Phdr), sz)) {
            Elf64_Phdr ph{};
            std::memcpy(&ph, d + off, sizeof(ph));
            p_type = ph.p_type; p_flags = ph.p_flags; p_offset = ph.p_offset;
            p_vaddr = ph.p_vaddr; p_filesz = ph.p_filesz; p_memsz = ph.p_memsz;
        } else if (!h.is64 && InBounds(off, sizeof(Elf32_Phdr), sz)) {
            Elf32_Phdr ph{};
            std::memcpy(&ph, d + off, sizeof(ph));
            p_type = ph.p_type; p_flags = ph.p_flags; p_offset = ph.p_offset;
            p_vaddr = ph.p_vaddr; p_filesz = ph.p_filesz; p_memsz = ph.p_memsz;
        } else {
            continue;
        }
        if (p_type == PT_LOAD) segs.push_back({p_vaddr, p_offset, p_filesz, p_memsz, (p_flags & PF_X) != 0});
        else if (p_type == PT_GNU_RELRO) has_relro = true;
        else if (p_type == PT_GNU_STACK) nx_stack = (p_flags & PF_X) == 0;
        else if (p_type == PT_DYNAMIC) { dyn_off = p_offset; dyn_sz = p_filesz; }
    }
#else
    (void)d; (void)sz; (void)h;
#endif
    return segs;
}

uint64_t VaToFileOffset(const std::vector<LoadSegment>& segs, uint64_t va) {
    for (const auto& s : segs) {
        if (va >= s.vaddr && va < s.vaddr + s.filesz) return s.offset + (va - s.vaddr);
    }
    return UINT64_MAX;
}

uint64_t FileOffsetToVa(const std::vector<LoadSegment>& segs, uint64_t off) {
    for (const auto& s : segs) {
        if (off >= s.offset && off < s.offset + s.filesz) return s.vaddr + (off - s.offset);
    }
    return off;
}

} // namespace splicer::elf_detail

namespace splicer {

namespace {
const char* MachineName(uint16_t m) {
#if defined(__unix__) || defined(__ANDROID__)
    switch (m) {
        case EM_AARCH64: return "AArch64";
        case EM_X86_64: return "x86_64";
        case EM_ARM: return "ARM32";
        case EM_386: return "x86";
        default: return "Unknown";
    }
#else
    (void)m;
    return "Unknown";
#endif
}
} // namespace

std::string AnalyzeElfFileJson(std::string_view path) {
#if defined(__unix__) || defined(__ANDROID__)
    using namespace elf_detail;
    MappedFile mf(path);
    if (!mf.Valid()) return "{\"ok\":false,\"error\":\"cannot open or map ELF file\"}";
    const ParsedHeader h = ParseElfHeader(mf.Data(), mf.Size());
    if (!h.ok) return "{\"ok\":false,\"error\":\"invalid ELF magic or unsupported endianness\"}";

    bool has_relro = false, nx_stack = true;
    uint64_t dyn_off = 0, dyn_sz = 0;
    auto segs = ReadLoadSegments(mf.Data(), mf.Size(), h, has_relro, nx_stack, dyn_off, dyn_sz);

    std::string soname;
    std::vector<std::string> needed;
    bool bind_now = false;
    uint64_t init_arr_sz = 0, strtab_va = 0, strtab_sz = 0, soname_off = UINT64_MAX;
    std::vector<uint64_t> needed_offs;

    const size_t dyn_ent = h.is64 ? sizeof(Elf64_Dyn) : sizeof(Elf32_Dyn);
    if (dyn_off > 0 && InBounds(dyn_off, dyn_sz, mf.Size())) {
        for (uint64_t off = dyn_off; off + dyn_ent <= dyn_off + dyn_sz; off += dyn_ent) {
            int64_t tag = 0;
            uint64_t val = 0;
            if (h.is64) {
                Elf64_Dyn dn{};
                std::memcpy(&dn, mf.Data() + off, sizeof(dn));
                tag = dn.d_tag; val = dn.d_un.d_val;
            } else {
                Elf32_Dyn dn{};
                std::memcpy(&dn, mf.Data() + off, sizeof(dn));
                tag = dn.d_tag; val = dn.d_un.d_val;
            }
            if (tag == DT_NULL) break;
            if (tag == DT_STRTAB) strtab_va = val;
            else if (tag == DT_STRSZ) strtab_sz = val;
            else if (tag == DT_NEEDED) needed_offs.push_back(val);
            else if (tag == DT_SONAME) soname_off = val;
            else if (tag == DT_BIND_NOW || (tag == DT_FLAGS && (val & DF_BIND_NOW))) bind_now = true;
            else if (tag == DT_FLAGS_1 && (val & 0x00000001ULL)) bind_now = true;
            else if (tag == DT_INIT_ARRAYSZ) init_arr_sz = val;
        }
    }

    uint64_t strtab_off = VaToFileOffset(segs, strtab_va);
    if (strtab_off != UINT64_MAX && InBounds(strtab_off, strtab_sz, mf.Size())) {
        if (soname_off < strtab_sz) soname = ReadCStringBounded(mf.Data(), strtab_off + strtab_sz, strtab_off + soname_off);
        for (uint64_t noff : needed_offs) {
            if (noff < strtab_sz) needed.push_back(ReadCStringBounded(mf.Data(), strtab_off + strtab_sz, strtab_off + noff));
        }
    }

    auto syms = CollectSymbols(mf.Data(), mf.Size(), h);
    size_t exports = 0, imports = 0;
    bool has_canary = false;
    for (const auto& s : syms) {
        if (s.direction == "EXPORT") ++exports; else ++imports;
        if (s.name == "__stack_chk_fail") has_canary = true;
    }

    const char* relro_str = has_relro ? (bind_now ? "Full" : "Partial") : "None";
    const size_t ptr_sz = h.is64 ? 8U : 4U;
    std::ostringstream oss;
    oss << "{\"ok\":true,\"path\":\"" << JsonEscape(path) << "\","
        << "\"arch\":\"" << MachineName(h.machine) << "\",\"bits\":" << (h.is64 ? 64 : 32) << ','
        << "\"isPie\":" << (h.type == ET_DYN ? "true" : "false") << ','
        << "\"entryHex\":\"" << PtrToHex(static_cast<uintptr_t>(h.entry)) << "\","
        << "\"fileSize\":" << mf.Size() << ",\"soname\":\"" << JsonEscape(soname) << "\","
        << "\"relro\":\"" << relro_str << "\",\"nxStack\":" << (nx_stack ? "true" : "false") << ','
        << "\"hasCanary\":" << (has_canary ? "true" : "false") << ','
        << "\"initArrayCount\":" << (init_arr_sz / ptr_sz) << ','
        << "\"exportCount\":" << exports << ",\"importCount\":" << imports << ",\"neededLibs\":[";
    for (size_t i = 0; i < needed.size(); ++i) {
        if (i > 0) oss << ',';
        oss << "\"" << JsonEscape(needed[i]) << "\"";
    }
    oss << "]}";
    return oss.str();
#else
    (void)path;
    return "{\"ok\":false,\"error\":\"ELF analyzer requires Linux/Android\"}";
#endif
}

} // namespace splicer
