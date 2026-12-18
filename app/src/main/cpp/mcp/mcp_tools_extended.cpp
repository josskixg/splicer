#include "mcp/mcp_tools_extended.hpp"

#include <cstdlib>
#include <sstream>
#include <vector>

#include "agent/hook_bus.hpp"
#include "common/hex_json.hpp"
#include "daemon/ipc_protocol.hpp"
#include "daemon/zygote_watcher.hpp"
#include "mcp/mcp_protocol.hpp"
#include "overlay/overlay_protocol.hpp"

namespace splicer {

namespace {

std::string HandleHookBusState(std::string_view /*params*/) {
    return UnifiedHookBus::Instance().SerializeJson();
}

std::string HandleHookBusAttach(std::string_view params) {
    std::string target = ExtractJsonStringField(params, "target");
    std::string mod = ExtractJsonStringField(params, "module");
    if (target.empty() || mod.empty()) {
        return "{\"ok\":false,\"error\":\"target and module are required\"}";
    }
    uint64_t id = UnifiedHookBus::Instance().Attach(std::move(target), std::move(mod), 100);
    std::ostringstream oss;
    oss << "{\"ok\":true,\"nodeId\":" << id << ",\"bus\":"
        << UnifiedHookBus::Instance().SerializeJson() << "}";
    return oss.str();
}

std::string HandleHookBusClear(std::string_view /*params*/) {
    size_t n = UnifiedHookBus::Instance().ClearAll();
    std::ostringstream oss;
    oss << "{\"ok\":true,\"detached\":" << n << "}";
    return oss.str();
}

std::string ForwardDaemonCmd(std::string_view payload) {
    auto res = daemon::SendIpcRequest(daemon::kControlSocketName, payload, 1200);
    if (res.ok) return res.response;
    std::ostringstream oss;
    oss << "{\"ok\":false,\"daemonRunning\":false,\"error\":\""
        << JsonEscape(res.error) << "\"}";
    return oss.str();
}

std::string HandleDaemonStatus(std::string_view /*params*/) {
    return ForwardDaemonCmd("{\"cmd\":\"status\"}");
}

std::string HandleListProcesses(std::string_view /*params*/) {
    auto ipc = daemon::SendIpcRequest(daemon::kControlSocketName, "{\"cmd\":\"list_processes\"}", 800);
    if (ipc.ok) return ipc.response;

    const auto procs = daemon::EnumerateRunningProcesses(32);
    std::ostringstream oss;
    oss << "{\"ok\":true,\"source\":\"in_process_proc\",\"count\":" << procs.size()
        << ",\"processes\":[";
    for (size_t i = 0; i < procs.size(); ++i) {
        if (i > 0) oss << ',';
        oss << "{\"pid\":" << procs[i].pid
            << ",\"uid\":" << procs[i].uid
            << ",\"package\":\"" << JsonEscape(procs[i].package_name) << "\"}";
    }
    oss << "]}";
    return oss.str();
}

std::string HandleDaemonWatch(std::string_view params) {
    std::string pkg = ExtractJsonStringField(params, "package");
    if (pkg.empty()) return "{\"ok\":false,\"error\":\"package is required\"}";
    std::string payload = "{\"cmd\":\"watch_add\",\"package\":\"" + JsonEscape(pkg) + "\"}";
    return ForwardDaemonCmd(payload);
}

std::string HandleDaemonLog(std::string_view /*params*/) {
    return ForwardDaemonCmd("{\"cmd\":\"read_log\"}");
}

std::string HandleOverlayPush(std::string_view params) {
    std::string kind = ExtractJsonStringField(params, "kind");
    std::string label = ExtractJsonStringField(params, "label");
    std::string color = ExtractJsonStringField(params, "color");
    if (kind.empty()) kind = "text";
    if (label.empty()) label = "Splicer Telemetry HUD";
    if (color.empty()) color = "#00E5FF";

    std::vector<OverlayPrimitive> frame;
    OverlayPrimitive box;
    box.kind = "rect";
    box.x = 24.0f;
    box.y = 24.0f;
    box.x2 = 280.0f;
    box.y2 = 92.0f;
    box.color_hex = color;
    box.label = label;
    frame.push_back(std::move(box));

    OverlayPrimitive item;
    item.kind = std::move(kind);
    item.x = 36.0f;
    item.y = 58.0f;
    item.x2 = 240.0f;
    item.y2 = 58.0f;
    item.radius = 18.0f;
    item.color_hex = std::move(color);
    item.label = std::move(label);
    frame.push_back(std::move(item));

    OverlayFrameQueue::Instance().SubmitFrame(std::move(frame));
    return OverlayFrameQueue::Instance().SerializeCurrentFrameJson();
}

std::string HandleOverlayClear(std::string_view /*params*/) {
    OverlayFrameQueue::Instance().Clear();
    return OverlayFrameQueue::Instance().SerializeCurrentFrameJson();
}

} // namespace

void RegisterExtendedMcpTools(McpToolRegistry& registry) {
    registry.Register({
        "splicer_hook_bus_state",
        "Inspect active chained handlers in the in-process Unified Hook Bus.",
        "{\"type\":\"object\",\"properties\":{}}",
        &HandleHookBusState
    });
    registry.Register({
        "splicer_hook_bus_attach",
        "Attach a prioritized module handler onto a target symbol in the Unified Hook Bus.",
        "{\"type\":\"object\",\"properties\":{\"target\":{\"type\":\"string\"},\"module\":{\"type\":\"string\"}}}",
        &HandleHookBusAttach
    });
    registry.Register({
        "splicer_hook_bus_clear",
        "Detach all active Unified Hook Bus handlers cleanly.",
        "{\"type\":\"object\",\"properties\":{}}",
        &HandleHookBusClear
    });
    registry.Register({
        "splicer_daemon_status",
        "Query live status of splicerd over authenticated @splicer_ctrl_v1 IPC.",
        "{\"type\":\"object\",\"properties\":{}}",
        &HandleDaemonStatus
    });
    registry.Register({
        "splicer_list_processes",
        "Enumerate visible running processes via splicerd or /proc fallback.",
        "{\"type\":\"object\",\"properties\":{}}",
        &HandleListProcesses
    });
    registry.Register({
        "splicer_daemon_watch",
        "Register a package name on splicerd's CN_PROC Zygote spawn observer.",
        "{\"type\":\"object\",\"properties\":{\"package\":{\"type\":\"string\"}}}",
        &HandleDaemonWatch
    });
    registry.Register({
        "splicer_daemon_log",
        "Read recent diagnostic events from splicerd's ring buffer.",
        "{\"type\":\"object\",\"properties\":{}}",
        &HandleDaemonLog
    });
    registry.Register({
        "splicer_overlay_frame",
        "Submit a diagnostic HUD primitive frame to Splicer's OverlayFrameQueue.",
        "{\"type\":\"object\",\"properties\":{\"kind\":{\"type\":\"string\"},\"label\":{\"type\":\"string\"},\"color\":{\"type\":\"string\"}}}",
        &HandleOverlayPush
    });
    registry.Register({
        "splicer_overlay_clear",
        "Clear all diagnostic primitives from Splicer's OverlayFrameQueue.",
        "{\"type\":\"object\",\"properties\":{}}",
        &HandleOverlayClear
    });
}

} // namespace splicer
