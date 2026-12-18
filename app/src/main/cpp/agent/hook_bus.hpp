#pragma once

#include <cstdint>
#include <mutex>
#include <string>
#include <string_view>
#include <vector>

namespace splicer {

/**
 * Represents one registered handler node inside a per-target Unified Hook Bus chain.
 * Prevents the classic `.implementation` overwrite bug by chaining handlers by priority.
 */
struct HookBusNode {
    uint64_t node_id = 0;
    std::string target_symbol;
    std::string module_id;
    int priority = 100;
    bool enabled = true;
    std::string lifecycle_state; // "ATTACHED", "DISABLED", "DETACHED"
};

/**
 * Mediator + Chain-of-Responsibility Pattern: owns a single dispatch slot per
 * target symbol and orders multiple independent subscribers deterministically.
 */
class UnifiedHookBus {
public:
    static UnifiedHookBus& Instance();

    uint64_t Attach(std::string target_symbol, std::string module_id, int priority = 100);
    bool SetEnabled(uint64_t node_id, bool enabled);
    bool Detach(uint64_t node_id);
    size_t ClearAll();

    std::vector<HookBusNode> Snapshot() const;
    size_t ActiveCount() const;
    std::string SerializeJson() const;

private:
    UnifiedHookBus() = default;
    mutable std::mutex mu_;
    uint64_t next_id_ = 0;
    std::vector<HookBusNode> nodes_;
};

} // namespace splicer
