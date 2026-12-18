#include "mcp/mcp_protocol.hpp"
#include "mcp/mcp_tools_elf.hpp"
#include "mcp/mcp_tools_extended.hpp"

#include <cctype>
#include <sstream>

#include "common/hex_json.hpp"
#include "splice/aob_scanner.hpp"
#include "splice/splice_engine.hpp"
#include "system/proc_maps.hpp"

namespace splicer {

namespace {

std::string ExtractJsonIdRaw(std::string_view json) {
    size_t pos = json.find("\"id\"");
    if (pos == std::string_view::npos) return "null";
    pos = json.find(':', pos + 4);
    if (pos == std::string_view::npos) return "null";
    ++pos;
    while (pos < json.size() && std::isspace(static_cast<unsigned char>(json[pos]))) ++pos;
    if (pos >= json.size()) return "null";

    if (json[pos] == '"') {
        size_t end = pos + 1;
        while (end < json.size()) {
            if (json[end] == '\\') {
                end += 2;
                continue;
            }
            if (json[end] == '"') {
                return std::string(json.substr(pos, end - pos + 1));
            }
            ++end;
        }
        return "null";
    }

    size_t end = pos;
    while (end < json.size() &&
           (std::isdigit(static_cast<unsigned char>(json[end])) || json[end] == '-')) {
        ++end;
    }
    if (end == pos) return "null";
    return std::string(json.substr(pos, end - pos));
}

std::string WrapMcpTextResult(std::string_view id_raw, std::string_view payload_json) {
    std::ostringstream oss;
    oss << "{\"jsonrpc\":\"2.0\",\"id\":" << id_raw
        << ",\"result\":{\"content\":[{\"type\":\"text\",\"text\":\""
        << JsonEscape(payload_json) << "\"}],\"isError\":false}}";
    return oss.str();
}

std::string MakeJsonRpcError(std::string_view id_raw, int code, std::string_view msg) {
    std::ostringstream oss;
    oss << "{\"jsonrpc\":\"2.0\",\"id\":" << id_raw
        << ",\"error\":{\"code\":" << code
        << ",\"message\":\"" << JsonEscape(msg) << "\"}}";
    return oss.str();
}

// Built-in Command Handlers
std::string HandleStatusTool(std::string_view /*params*/) {
    return SerializeEnvironmentStatusJson();
}

std::string HandleListMapsTool(std::string_view /*params*/) {
    return SerializeProcessModulesJson(32);
}

std::string HandleAobScanTool(std::string_view params_scope) {
    const std::string pattern = ExtractJsonStringField(params_scope, "pattern");
    return RunAobBenchmarkJson(pattern);
}

std::string HandleSelfSpliceTool(std::string_view /*params*/) {
    return SerializeSelfSpliceReportJson(ExecuteSelfSplicePoC());
}

std::string HandleSpliceLedgerTool(std::string_view /*params*/) {
    return SerializeSpliceLedgerJson();
}

} // namespace

std::string ExtractJsonStringField(std::string_view json, std::string_view key) {
    std::string needle = "\"" + std::string(key) + "\"";
    size_t pos = json.find(needle);
    if (pos == std::string_view::npos) return {};
    pos = json.find(':', pos + needle.size());
    if (pos == std::string_view::npos) return {};
    pos = json.find('"', pos + 1);
    if (pos == std::string_view::npos) return {};

    std::string out;
    for (size_t i = pos + 1; i < json.size(); ++i) {
        char c = json[i];
        if (c == '\\' && i + 1 < json.size()) {
            out.push_back(json[++i]);
        } else if (c == '"') {
            return out;
        } else {
            out.push_back(c);
        }
    }
    return {};
}

McpToolRegistry& McpToolRegistry::Instance() {
    static McpToolRegistry reg;
    return reg;
}

McpToolRegistry::McpToolRegistry() {
    Register({
        "splicer_status",
        "Probe live ABI, PID, page size, ELF count, root/kernel status, and active splice count.",
        "{\"type\":\"object\",\"properties\":{}}",
        &HandleStatusTool
    });
    Register({
        "splicer_list_maps",
        "Parse /proc/self/maps and verify in-process ELF64/32 module headers.",
        "{\"type\":\"object\",\"properties\":{}}",
        &HandleListMapsTool
    });
    Register({
        "splicer_aob_scan",
        "Compile and scan an IDA wildcard AOB byte pattern.",
        "{\"type\":\"object\",\"properties\":{\"pattern\":{\"type\":\"string\"}}}",
        &HandleAobScanTool
    });
    Register({
        "splicer_self_splice",
        "Execute live Acquire -> Cut -> Restore machine-code patch verification on an isolated RX page.",
        "{\"type\":\"object\",\"properties\":{}}",
        &HandleSelfSpliceTool
    });
    Register({
        "splicer_splice_ledger",
        "Inspect the Acquire -> Cut -> Restore Memento splice ledger.",
        "{\"type\":\"object\",\"properties\":{}}",
        &HandleSpliceLedgerTool
    });
    RegisterExtendedMcpTools(*this);
    RegisterElfMcpTools(*this);
}

void McpToolRegistry::Register(McpToolCommand command) {
    for (auto& existing : tools_) {
        if (existing.name == command.name) {
            existing = std::move(command);
            return;
        }
    }
    tools_.push_back(std::move(command));
}

std::string McpToolRegistry::SerializeToolsListJson() const {
    std::ostringstream oss;
    oss << "[";
    for (size_t i = 0; i < tools_.size(); ++i) {
        const auto& t = tools_[i];
        if (i > 0) oss << ',';
        oss << "{\"name\":\"" << JsonEscape(t.name)
            << "\",\"description\":\"" << JsonEscape(t.description)
            << "\",\"inputSchema\":" << t.input_schema_json << "}";
    }
    oss << "]";
    return oss.str();
}

std::optional<std::string> McpToolRegistry::ExecuteTool(
    std::string_view name,
    std::string_view params_scope) const {
    for (const auto& t : tools_) {
        if (t.name == name && t.handler != nullptr) {
            return t.handler(params_scope);
        }
    }
    return std::nullopt;
}

std::string DispatchMcpJsonRpc(std::string_view request_body) {
    const std::string id_raw = ExtractJsonIdRaw(request_body);
    const std::string method = ExtractJsonStringField(request_body, "method");

    if (method.empty()) {
        return MakeJsonRpcError(id_raw, -32600, "Invalid JSON-RPC 2.0 request: missing method");
    }

    if (method == "initialize") {
        std::ostringstream oss;
        oss << "{\"jsonrpc\":\"2.0\",\"id\":" << id_raw
            << ",\"result\":{\"protocolVersion\":\"2024-11-05\","
            << "\"capabilities\":{\"tools\":{}},"
            << "\"serverInfo\":{\"name\":\"splicer-mcp\",\"version\":\"0.1.0\"}}}";
        return oss.str();
    }

    if (method == "notifications/initialized" || method == "ping") {
        return std::string("{\"jsonrpc\":\"2.0\",\"id\":") + id_raw + ",\"result\":{}}";
    }

    if (method == "tools/list") {
        return std::string("{\"jsonrpc\":\"2.0\",\"id\":") + id_raw +
               ",\"result\":{\"tools\":" + McpToolRegistry::Instance().SerializeToolsListJson() +
               "}}";
    }

    if (method == "tools/call") {
        size_t params_pos = request_body.find("\"params\"");
        std::string_view scope = (params_pos == std::string_view::npos)
                                     ? request_body
                                     : request_body.substr(params_pos);
        const std::string tool = ExtractJsonStringField(scope, "name");
        if (auto out = McpToolRegistry::Instance().ExecuteTool(tool, scope)) {
            return WrapMcpTextResult(id_raw, *out);
        }
        return MakeJsonRpcError(id_raw, -32601, "Unknown Splicer MCP tool: " + tool);
    }

    return MakeJsonRpcError(id_raw, -32601, "Method not found: " + method);
}

} // namespace splicer
