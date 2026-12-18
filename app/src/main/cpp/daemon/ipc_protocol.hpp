#pragma once

#include <cstddef>
#include <cstdint>
#include <functional>
#include <optional>
#include <string>
#include <string_view>

namespace splicer::daemon {

inline constexpr const char* kControlSocketName = "splicer_ctrl_v1";
inline constexpr size_t kMaxIpcFrameBytes = 65536;

struct IpcPeerInfo {
    uint32_t pid = 0;
    uint32_t uid = 0;
    uint32_t gid = 0;
};

struct IpcCallResult {
    bool ok = false;
    int err_no = 0;
    std::string response;
    std::string error;
};

using IpcRequestHandler =
    std::function<std::string(std::string_view request, const IpcPeerInfo& peer)>;

/**
 * Abstract Unix-domain socket server for splicerd <-> app / agent IPC.
 * Verifies SO_PEERCRED (root or authorized app UID) on every connection.
 */
class AbstractIpcServer {
public:
    AbstractIpcServer() = default;
    ~AbstractIpcServer();

    AbstractIpcServer(const AbstractIpcServer&) = delete;
    AbstractIpcServer& operator=(const AbstractIpcServer&) = delete;

    bool Bind(std::string_view abstract_name, uint32_t allowed_uid = 0);
    bool AcceptOnce(const IpcRequestHandler& handler, int poll_timeout_ms = 250);
    void Close();

    bool IsOpen() const { return listen_fd_ >= 0; }
    int LastError() const { return last_errno_; }

private:
    int listen_fd_ = -1;
    uint32_t allowed_uid_ = 0;
    int last_errno_ = 0;
};

/**
 * Sends a single framed JSON line to an abstract Unix socket and returns the reply.
 */
IpcCallResult SendIpcRequest(
    std::string_view abstract_name,
    std::string_view payload_json,
    int timeout_ms = 1500);

bool ProbeDaemonSocket(std::string_view abstract_name = kControlSocketName);

} // namespace splicer::daemon
