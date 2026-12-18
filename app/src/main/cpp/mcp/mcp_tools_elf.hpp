#pragma once

namespace splicer {

class McpToolRegistry;

/**
 * Registers ELF64/32 dissection & hex inspection tools into McpToolRegistry (18 total tools).
 */
void RegisterElfMcpTools(McpToolRegistry& registry);

} // namespace splicer
