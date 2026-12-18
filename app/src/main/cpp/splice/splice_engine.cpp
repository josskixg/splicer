#include "splice/splice_engine.hpp"

#include <array>
#include <chrono>
#include <cstring>
#include <sstream>

#include "common/hex_json.hpp"
#include "splice/aob_scanner.hpp"

#if defined(__unix__) || defined(__ANDROID__)
#include <sys/mman.h>
#include <unistd.h>
#endif

namespace splicer {

ScopedPageWritable::ScopedPageWritable(void* target, size_t byte_len, size_t page_size)
    : target_addr_(reinterpret_cast<uintptr_t>(target)), byte_len_(byte_len) {
#if defined(__unix__) || defined(__ANDROID__)
    if (!target || byte_len == 0 || page_size == 0) return;
    page_start_ = target_addr_ & ~(static_cast<uintptr_t>(page_size) - 1U);
    const uintptr_t end_addr = target_addr_ + byte_len;
    const uintptr_t page_end =
        (end_addr + page_size - 1U) & ~(static_cast<uintptr_t>(page_size) - 1U);
    span_len_ = static_cast<size_t>(page_end - page_start_);

    if (mprotect(reinterpret_cast<void*>(page_start_), span_len_,
                 PROT_READ | PROT_WRITE | PROT_EXEC) == 0) {
        unlocked_ = true;
    }
#else
    (void)page_size;
#endif
}

ScopedPageWritable::~ScopedPageWritable() {
    if (unlocked_) {
        FlushAndRelockRx();
    }
}

bool ScopedPageWritable::FlushAndRelockRx() {
#if defined(__unix__) || defined(__ANDROID__)
    if (!unlocked_) return false;
    __builtin___clear_cache(
        reinterpret_cast<char*>(target_addr_),
        reinterpret_cast<char*>(target_addr_ + byte_len_));
    const int rc = mprotect(
        reinterpret_cast<void*>(page_start_), span_len_, PROT_READ | PROT_EXEC);
    unlocked_ = false;
    return rc == 0;
#else
    return false;
#endif
}

#if (defined(__unix__) || defined(__ANDROID__)) && (defined(__aarch64__) || defined(__x86_64__))
namespace {

bool WriteExecutablePatch(void* target, std::span<const uint8_t> payload, size_t page_size) {
    ScopedPageWritable guard(target, payload.size(), page_size);
    if (!guard.IsUnlocked()) return false;
    std::memcpy(target, payload.data(), payload.size());
    return guard.FlushAndRelockRx();
}

} // namespace
#endif

SpliceLedger& SpliceLedger::Instance() {
    static SpliceLedger store;
    return store;
}

uint64_t SpliceLedger::RecordAcquireAndCut(
    std::string label,
    uintptr_t addr,
    std::span<const uint8_t> orig,
    std::span<const uint8_t> patch,
    bool cut_ok) {
    std::lock_guard<std::mutex> lock(mu_);
    const uint64_t id = ++next_id_;
    SpliceRecord rec;
    rec.id = id;
    rec.label = std::move(label);
    rec.address = addr;
    rec.original_bytes.assign(orig.begin(), orig.end());
    rec.patched_bytes.assign(patch.begin(), patch.end());
    rec.active = cut_ok;
    rec.state = cut_ok ? "CUT" : "FAILED";
    records_.push_back(std::move(rec));
    if (records_.size() > 128) {
        records_.erase(records_.begin());
    }
    return id;
}

void SpliceLedger::MarkRestored(uint64_t id, bool ok) {
    std::lock_guard<std::mutex> lock(mu_);
    for (auto& rec : records_) {
        if (rec.id == id) {
            rec.active = false;
            rec.state = ok ? "RESTORED" : "RESTORE_FAILED";
            break;
        }
    }
}

std::vector<SpliceRecord> SpliceLedger::Snapshot() const {
    std::lock_guard<std::mutex> lock(mu_);
    return records_;
}

std::pair<size_t, size_t> SpliceLedger::Counts() const {
    std::lock_guard<std::mutex> lock(mu_);
    size_t active = 0;
    for (const auto& r : records_) {
        if (r.active) ++active;
    }
    return {active, records_.size()};
}

SelfSpliceReport ExecuteSelfSplicePoC() {
    SelfSpliceReport rep;
    rep.arch = CurrentAbiName();

#if (defined(__unix__) || defined(__ANDROID__)) && (defined(__aarch64__) || defined(__x86_64__))
    const auto t0 = std::chrono::steady_clock::now();
    long ps = sysconf(_SC_PAGESIZE);
    const size_t page_size = (ps > 0) ? static_cast<size_t>(ps) : 4096U;
    rep.page_size = page_size;

#if defined(__aarch64__)
    static constexpr std::array<uint8_t, 8> kOrigCode = {
        0x40, 0x05, 0x80, 0x52, 0xC0, 0x03, 0x5F, 0xD6
    };
    static constexpr std::array<uint8_t, 8> kPatchCode = {
        0x60, 0x0C, 0x80, 0x52, 0xC0, 0x03, 0x5F, 0xD6
    };
    static constexpr std::string_view kWildcardProbe = "60 0C ?? 52 C0 03 5F D6";
#elif defined(__x86_64__)
    static constexpr std::array<uint8_t, 6> kOrigCode = {
        0xB8, 0x2A, 0x00, 0x00, 0x00, 0xC3
    };
    static constexpr std::array<uint8_t, 6> kPatchCode = {
        0xB8, 0x63, 0x00, 0x00, 0x00, 0xC3
    };
    static constexpr std::string_view kWildcardProbe = "B8 63 ?? ?? 00 C3";
#endif

    void* page = mmap(nullptr, page_size, PROT_READ | PROT_WRITE,
                      MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
    if (page == MAP_FAILED || !page) {
        rep.detail = "mmap(MAP_ANONYMOUS) failed (SELinux execmem policy)";
        return rep;
    }

    rep.page_address = reinterpret_cast<uintptr_t>(page);
    std::memcpy(page, kOrigCode.data(), kOrigCode.size());
    __builtin___clear_cache(static_cast<char*>(page), static_cast<char*>(page) + kOrigCode.size());

    if (mprotect(page, page_size, PROT_READ | PROT_EXEC) != 0) {
        munmap(page, page_size);
        rep.detail = "mprotect(PROT_READ|PROT_EXEC) denied by SELinux policy";
        return rep;
    }

    using TargetFn = int (*)();
    auto fn = reinterpret_cast<TargetFn>(page);
    const auto* byte_view = static_cast<const uint8_t*>(page);

    std::vector<uint8_t> saved_original(byte_view, byte_view + kOrigCode.size());
    rep.before_hex = BytesToHex(saved_original);
    rep.baseline_value = fn();

    const bool cut_ok = WriteExecutablePatch(page, kPatchCode, page_size);
    rep.ledger_id = SpliceLedger::Instance().RecordAcquireAndCut(
        "self_splice_demo_fn", rep.page_address, saved_original, kPatchCode, cut_ok);

    if (!cut_ok) {
        munmap(page, page_size);
        rep.detail = "ScopedPageWritable failed during CUT transition";
        return rep;
    }

    rep.cut_hex = BytesToHex(std::span<const uint8_t>(byte_view, kPatchCode.size()));
    rep.spliced_value = fn();

    if (auto pat = CompileAobPattern(kWildcardProbe)) {
        auto hits = ScanAob(std::span<const uint8_t>(byte_view, 64), *pat, 4);
        if (!hits.empty()) rep.aob_match_offset = static_cast<int64_t>(hits.front());
    }

    const bool restore_ok = WriteExecutablePatch(page, saved_original, page_size);
    SpliceLedger::Instance().MarkRestored(rep.ledger_id, restore_ok);
    rep.after_hex = BytesToHex(std::span<const uint8_t>(byte_view, saved_original.size()));
    rep.restored_value = fn();
    munmap(page, page_size);

    const auto t1 = std::chrono::steady_clock::now();
    rep.elapsed_us = static_cast<uint64_t>(
        std::chrono::duration_cast<std::chrono::microseconds>(t1 - t0).count());
    rep.ok = restore_ok && (rep.baseline_value == 42) &&
             (rep.spliced_value == 99) && (rep.restored_value == 42) &&
             (rep.before_hex == rep.after_hex);
    rep.detail = rep.ok
                     ? "Acquire -> Cut (42->99) -> AOB Verify -> Restore (99->42) verified cleanly"
                     : "State mismatch detected during self-splice verification";
    return rep;
#else
    rep.detail = "Self-splice machine-code execution requires ARM64 or x86_64 POSIX runtime";
    return rep;
#endif
}

std::string SerializeSelfSpliceReportJson(const SelfSpliceReport& r) {
    std::ostringstream oss;
    oss << "{"
        << "\"ok\":" << (r.ok ? "true" : "false") << ','
        << "\"arch\":\"" << JsonEscape(r.arch) << "\","
        << "\"ledgerId\":" << r.ledger_id << ','
        << "\"pageAddress\":\"" << PtrToHex(r.page_address) << "\","
        << "\"pageSize\":" << r.page_size << ','
        << "\"baselineValue\":" << r.baseline_value << ','
        << "\"splicedValue\":" << r.spliced_value << ','
        << "\"restoredValue\":" << r.restored_value << ','
        << "\"aobMatchOffset\":" << r.aob_match_offset << ','
        << "\"elapsedUs\":" << r.elapsed_us << ','
        << "\"beforeHex\":\"" << JsonEscape(r.before_hex) << "\","
        << "\"cutHex\":\"" << JsonEscape(r.cut_hex) << "\","
        << "\"afterHex\":\"" << JsonEscape(r.after_hex) << "\","
        << "\"detail\":\"" << JsonEscape(r.detail) << "\""
        << "}";
    return oss.str();
}

std::string SerializeSpliceLedgerJson() {
    const auto snap = SpliceLedger::Instance().Snapshot();
    std::ostringstream oss;
    oss << "[";
    for (size_t i = 0; i < snap.size(); ++i) {
        const auto& rec = snap[i];
        if (i > 0) oss << ',';
        oss << "{"
            << "\"id\":" << rec.id << ','
            << "\"label\":\"" << JsonEscape(rec.label) << "\","
            << "\"address\":\"" << PtrToHex(rec.address) << "\","
            << "\"originalHex\":\"" << BytesToHex(rec.original_bytes) << "\","
            << "\"patchedHex\":\"" << BytesToHex(rec.patched_bytes) << "\","
            << "\"active\":" << (rec.active ? "true" : "false") << ','
            << "\"state\":\"" << JsonEscape(rec.state) << "\""
            << "}";
    }
    oss << "]";
    return oss.str();
}

} // namespace splicer
