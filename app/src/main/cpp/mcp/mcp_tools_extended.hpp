#pragma once

namespace splicer {

class McpToolRegistry;

/**
 * Registers Unified Hook Bus, splicerd IPC observer, and Overlay HUD MCP tools
 * into McpToolRegistry without bloating mcp_protocol.cpp.
 */
void RegisterExtendedMcpTools(McpToolRegistry& registry);

} // namespace splicer
