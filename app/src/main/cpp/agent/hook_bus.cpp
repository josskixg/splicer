#include "agent/hook_bus.hpp"

#include <algorithm>
#include <sstream>

#include "common/hex_json.hpp"

namespace splicer {

UnifiedHookBus& UnifiedHookBus::Instance() {
    static UnifiedHookBus bus;
    return bus;
}

uint64_t UnifiedHookBus::Attach(std::string target_symbol, std::string module_id, int priority) {
    if (target_symbol.empty() || module_id.empty()) return 0;
    std::lock_guard<std::mutex> lock(mu_);

    // Prevent duplicate registration of the same (target, module) pair.
    for (auto& existing : nodes_) {
        if (existing.target_symbol == target_symbol &&
            existing.module_id == module_id &&
            existing.lifecycle_state != "DETACHED") {
            existing.priority = priority;
            existing.enabled = true;
            existing.lifecycle_state = "ATTACHED";
            return existing.node_id;
        }
    }

    HookBusNode node;
    node.node_id = ++next_id_;
    node.target_symbol = std::move(target_symbol);
    node.module_id = std::move(module_id);
    node.priority = priority;
    node.enabled = true;
    node.lifecycle_state = "ATTACHED";
    nodes_.push_back(std::move(node));

    std::stable_sort(nodes_.begin(), nodes_.end(), [](const HookBusNode& a, const HookBusNode& b) {
        if (a.target_symbol != b.target_symbol) return a.target_symbol < b.target_symbol;
        return a.priority < b.priority;
    });
    return next_id_;
}

bool UnifiedHookBus::SetEnabled(uint64_t node_id, bool enabled) {
    std::lock_guard<std::mutex> lock(mu_);
    for (auto& n : nodes_) {
        if (n.node_id == node_id && n.lifecycle_state != "DETACHED") {
            n.enabled = enabled;
            n.lifecycle_state = enabled ? "ATTACHED" : "DISABLED";
            return true;
        }
    }
    return false;
}

bool UnifiedHookBus::Detach(uint64_t node_id) {
    std::lock_guard<std::mutex> lock(mu_);
    for (auto& n : nodes_) {
        if (n.node_id == node_id && n.lifecycle_state != "DETACHED") {
            n.enabled = false;
            n.lifecycle_state = "DETACHED";
            return true;
        }
    }
    return false;
}

size_t UnifiedHookBus::ClearAll() {
    std::lock_guard<std::mutex> lock(mu_);
    size_t detached = 0;
    for (auto& n : nodes_) {
        if (n.lifecycle_state != "DETACHED") {
            n.enabled = false;
            n.lifecycle_state = "DETACHED";
            ++detached;
        }
    }
    return detached;
}

std::vector<HookBusNode> UnifiedHookBus::Snapshot() const {
    std::lock_guard<std::mutex> lock(mu_);
    return nodes_;
}

size_t UnifiedHookBus::ActiveCount() const {
    std::lock_guard<std::mutex> lock(mu_);
    size_t count = 0;
    for (const auto& n : nodes_) {
        if (n.enabled && n.lifecycle_state == "ATTACHED") ++count;
    }
    return count;
}

std::string UnifiedHookBus::SerializeJson() const {
    const auto list = Snapshot();
    std::ostringstream oss;
    oss << "{\"activeCount\":" << ActiveCount() << ",\"nodes\":[";
    for (size_t i = 0; i < list.size(); ++i) {
        const auto& n = list[i];
        if (i > 0) oss << ',';
        oss << "{"
            << "\"id\":" << n.node_id << ','
            << "\"target\":\"" << JsonEscape(n.target_symbol) << "\","
            << "\"module\":\"" << JsonEscape(n.module_id) << "\","
            << "\"priority\":" << n.priority << ','
            << "\"enabled\":" << (n.enabled ? "true" : "false") << ','
            << "\"state\":\"" << JsonEscape(n.lifecycle_state) << "\""
            << "}";
    }
    oss << "]}";
    return oss.str();
}

} // namespace splicer
