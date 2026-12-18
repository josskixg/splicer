/**
 * Splicer v0.1.0 — r2_agent.js
 * Lightweight radare2-style command dispatcher mapped to Splicer MCP/native diagnostics.
 */
(function (root) {
    "use strict";

    function buildMcpCommand(r2Cmd) {
        const trimmed = String(r2Cmd || "").trim();
        if (trimmed === "iM" || trimmed === "il") {
            return { method: "tools/call", params: { name: "splicer_list_maps", arguments: {} } };
        }
        if (trimmed === "i" || trimmed === "iI") {
            return { method: "tools/call", params: { name: "splicer_status", arguments: {} } };
        }
        if (trimmed.startsWith("/x ")) {
            const pattern = trimmed.slice(3).trim();
            return { method: "tools/call", params: { name: "splicer_aob_scan", arguments: { pattern } } };
        }
        if (trimmed === "ps" || trimmed === "dp") {
            return { method: "tools/call", params: { name: "splicer_list_processes", arguments: {} } };
        }
        if (trimmed === "db") {
            return { method: "tools/call", params: { name: "splicer_hook_bus_state", arguments: {} } };
        }
        return { error: "Unsupported r2 command in Splicer v0.1.0: " + trimmed };
    }

    root.r2 = {
        version: "0.1.0",
        translateToMcp: buildMcpCommand,
        commands: ["i", "iM", "il", "/x <hex-pattern>", "dp", "db"]
    };
})(typeof globalThis !== "undefined" ? globalThis : this);
