#pragma once

#include <cstdint>
#include <string>

namespace splicer {

/**
 * Gatekeeper / Middleware Transport Server:
 * - Binds strictly to 127.0.0.1 (INADDR_LOOPBACK)
 * - Enforces bounded HTTP framing, POST /mcp endpoint, and constant-time X-Api-Key auth
 * - Delegates authenticated payloads to McpToolRegistry via DispatchMcpJsonRpc
 */
class McpLoopbackServer {
public:
    static McpLoopbackServer& Instance();

    bool Start(uint16_t port, std::string api_key);
    void Stop();
    std::string GetStateJson() const;

private:
    McpLoopbackServer() = default;
    ~McpLoopbackServer();
    McpLoopbackServer(const McpLoopbackServer&) = delete;
    McpLoopbackServer& operator=(const McpLoopbackServer&) = delete;

    void AcceptLoop(int listen_fd);
    void HandleClient(int client_fd);
    void AppendAccessLog(std::string entry);
};

} // namespace splicer
