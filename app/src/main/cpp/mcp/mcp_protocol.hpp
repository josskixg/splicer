#pragma once

#include <optional>
#include <string>
#include <string_view>
#include <vector>

namespace splicer {

using McpToolHandler = std::string (*)(std::string_view params_scope);

/**
 * Command descriptor for an MCP tool registered inside McpToolRegistry.
 */
struct McpToolCommand {
    std::string name;
    std::string description;
    std::string input_schema_json;
    McpToolHandler handler = nullptr;
};

/**
 * Command + Registry Pattern: decouples JSON-RPC 2.0 routing from individual
 * reverse-engineering tool implementations (Open/Closed Principle).
 */
class McpToolRegistry {
public:
    static McpToolRegistry& Instance();

    void Register(McpToolCommand command);
    std::string SerializeToolsListJson() const;
    std::optional<std::string> ExecuteTool(
        std::string_view name,
        std::string_view params_scope) const;

private:
    McpToolRegistry();
    std::vector<McpToolCommand> tools_;
};

// Helpers shared by protocol & transport layers
std::string ExtractJsonStringField(std::string_view json, std::string_view key);
std::string DispatchMcpJsonRpc(std::string_view request_body);

} // namespace splicer
