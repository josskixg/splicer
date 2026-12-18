#pragma once

#include <cstddef>
#include <cstdint>
#include <mutex>
#include <span>
#include <string>
#include <utility>
#include <vector>

namespace splicer {

/**
 * Memento snapshot of an instruction patch site (Acquire -> Cut -> Restore).
 */
struct SpliceRecord {
    uint64_t id = 0;
    std::string label;
    uintptr_t address = 0;
    std::vector<uint8_t> original_bytes;
    std::vector<uint8_t> patched_bytes;
    bool active = false;
    std::string state; // "CUT", "RESTORED", "FAILED", "RESTORE_FAILED"
};

struct SelfSpliceReport {
    bool ok = false;
    std::string arch;
    uint64_t ledger_id = 0;
    uintptr_t page_address = 0;
    size_t page_size = 0;
    int baseline_value = 0;
    int spliced_value = 0;
    int restored_value = 0;
    int64_t aob_match_offset = -1;
    uint64_t elapsed_us = 0;
    std::string before_hex;
    std::string cut_hex;
    std::string after_hex;
    std::string detail;
};

/**
 * RAII W^X Guard: temporarily unlocks page-aligned RWX permissions for instruction
 * writing and guarantees I-Cache flush + RX restoration on scope exit.
 */
class ScopedPageWritable {
public:
    ScopedPageWritable(void* target, size_t byte_len, size_t page_size);
    ~ScopedPageWritable();

    ScopedPageWritable(const ScopedPageWritable&) = delete;
    ScopedPageWritable& operator=(const ScopedPageWritable&) = delete;

    bool IsUnlocked() const { return unlocked_; }
    bool FlushAndRelockRx();

private:
    uintptr_t target_addr_ = 0;
    size_t byte_len_ = 0;
    uintptr_t page_start_ = 0;
    size_t span_len_ = 0;
    bool unlocked_ = false;
};

/**
 * Thread-safe Memento Caretaker for active and historical splice transactions.
 */
class SpliceLedger {
public:
    static SpliceLedger& Instance();

    uint64_t RecordAcquireAndCut(
        std::string label,
        uintptr_t addr,
        std::span<const uint8_t> orig,
        std::span<const uint8_t> patch,
        bool cut_ok);

    void MarkRestored(uint64_t id, bool ok);
    std::vector<SpliceRecord> Snapshot() const;
    std::pair<size_t, size_t> Counts() const;

private:
    SpliceLedger() = default;
    mutable std::mutex mu_;
    uint64_t next_id_ = 0;
    std::vector<SpliceRecord> records_;
};

SelfSpliceReport ExecuteSelfSplicePoC();
std::string SerializeSelfSpliceReportJson(const SelfSpliceReport& report);
std::string SerializeSpliceLedgerJson();

} // namespace splicer
