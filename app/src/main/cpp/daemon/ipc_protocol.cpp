#include "daemon/ipc_protocol.hpp"

#include <cerrno>
#include <cstring>

#if defined(__unix__) || defined(__ANDROID__)
#include <poll.h>
#include <sys/socket.h>
#include <sys/time.h>
#include <sys/un.h>
#include <unistd.h>
#endif

namespace splicer::daemon {

namespace {

#if defined(__unix__) || defined(__ANDROID__)
bool MakeAbstractAddr(std::string_view name, sockaddr_un& addr, socklen_t& len) {
    if (name.empty() || name.size() + 2 > sizeof(addr.sun_path)) return false;
    std::memset(&addr, 0, sizeof(addr));
    addr.sun_family = AF_UNIX;
    addr.sun_path[0] = '\0';
    std::memcpy(addr.sun_path + 1, name.data(), name.size());
    len = static_cast<socklen_t>(offsetof(sockaddr_un, sun_path) + 1 + name.size());
    return true;
}

void SetSocketTimeout(int fd, int timeout_ms) {
    timeval tv{};
    tv.tv_sec = timeout_ms / 1000;
    tv.tv_usec = (timeout_ms % 1000) * 1000;
    setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &tv, sizeof(tv));
    setsockopt(fd, SOL_SOCKET, SO_SNDTIMEO, &tv, sizeof(tv));
}

bool WriteAll(int fd, const char* data, size_t len) {
    size_t sent = 0;
    while (sent < len) {
        ssize_t n = send(fd, data + sent, len - sent, MSG_NOSIGNAL);
        if (n <= 0) {
            if (n < 0 && errno == EINTR) continue;
            return false;
        }
        sent += static_cast<size_t>(n);
    }
    return true;
}

std::string ReadBoundedLine(int fd, size_t max_bytes) {
    std::string out;
    out.reserve(256);
    char buf[1024];
    while (out.size() < max_bytes) {
        size_t want = std::min(sizeof(buf), max_bytes - out.size());
        ssize_t n = recv(fd, buf, want, 0);
        if (n <= 0) {
            if (n < 0 && errno == EINTR) continue;
            break;
        }
        for (ssize_t i = 0; i < n; ++i) {
            if (buf[i] == '\n') return out;
            out.push_back(buf[i]);
        }
    }
    return out;
}
#endif

} // namespace

AbstractIpcServer::~AbstractIpcServer() {
    Close();
}

bool AbstractIpcServer::Bind(std::string_view abstract_name, uint32_t allowed_uid) {
    Close();
    allowed_uid_ = allowed_uid;
#if defined(__unix__) || defined(__ANDROID__)
    sockaddr_un addr{};
    socklen_t len = 0;
    if (!MakeAbstractAddr(abstract_name, addr, len)) {
        last_errno_ = EINVAL;
        return false;
    }
    int fd = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0);
    if (fd < 0) {
        last_errno_ = errno;
        return false;
    }
    if (bind(fd, reinterpret_cast<const sockaddr*>(&addr), len) != 0) {
        last_errno_ = errno;
        close(fd);
        return false;
    }
    if (listen(fd, 16) != 0) {
        last_errno_ = errno;
        close(fd);
        return false;
    }
    listen_fd_ = fd;
    last_errno_ = 0;
    return true;
#else
    (void)abstract_name;
    last_errno_ = ENOSYS;
    return false;
#endif
}

bool AbstractIpcServer::AcceptOnce(const IpcRequestHandler& handler, int poll_timeout_ms) {
#if defined(__unix__) || defined(__ANDROID__)
    if (listen_fd_ < 0) return false;
    pollfd pfd{};
    pfd.fd = listen_fd_;
    pfd.events = POLLIN;
    int pr = poll(&pfd, 1, poll_timeout_ms);
    if (pr <= 0) return false;

    int client_fd = accept(listen_fd_, nullptr, nullptr);
    if (client_fd < 0) return false;
    SetSocketTimeout(client_fd, 2000);

    IpcPeerInfo peer{};
#if defined(SO_PEERCRED)
    ucred cred{};
    socklen_t cred_len = sizeof(cred);
    if (getsockopt(client_fd, SOL_SOCKET, SO_PEERCRED, &cred, &cred_len) == 0) {
        peer.pid = static_cast<uint32_t>(cred.pid);
        peer.uid = static_cast<uint32_t>(cred.uid);
        peer.gid = static_cast<uint32_t>(cred.gid);
    }
#endif

    // Authorize root (uid 0), shell (2000), or explicit allowed app UID.
    const bool uid_ok = (peer.uid == 0 || peer.uid == 2000 ||
                         allowed_uid_ == 0 || peer.uid == allowed_uid_);
    std::string reply;
    if (!uid_ok) {
        reply = "{\"ok\":false,\"error\":\"unauthorized peer uid\"}";
    } else {
        std::string req = ReadBoundedLine(client_fd, kMaxIpcFrameBytes);
        reply = handler ? handler(req, peer) : std::string("{\"ok\":false,\"error\":\"no handler\"}");
    }

    reply.push_back('\n');
    WriteAll(client_fd, reply.data(), reply.size());
    close(client_fd);
    return true;
#else
    (void)handler;
    (void)poll_timeout_ms;
    return false;
#endif
}

void AbstractIpcServer::Close() {
#if defined(__unix__) || defined(__ANDROID__)
    if (listen_fd_ >= 0) {
        close(listen_fd_);
        listen_fd_ = -1;
    }
#endif
}

IpcCallResult SendIpcRequest(
    std::string_view abstract_name,
    std::string_view payload_json,
    int timeout_ms) {
    IpcCallResult res;
#if defined(__unix__) || defined(__ANDROID__)
    sockaddr_un addr{};
    socklen_t len = 0;
    if (!MakeAbstractAddr(abstract_name, addr, len)) {
        res.err_no = EINVAL;
        res.error = "invalid abstract socket name";
        return res;
    }
    int fd = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0);
    if (fd < 0) {
        res.err_no = errno;
        res.error = std::strerror(errno);
        return res;
    }
    SetSocketTimeout(fd, timeout_ms);
    if (connect(fd, reinterpret_cast<const sockaddr*>(&addr), len) != 0) {
        res.err_no = errno;
        res.error = std::strerror(errno);
        close(fd);
        return res;
    }

    std::string frame(payload_json);
    frame.push_back('\n');
    if (!WriteAll(fd, frame.data(), frame.size())) {
        res.err_no = errno;
        res.error = "ipc write failed";
        close(fd);
        return res;
    }

    res.response = ReadBoundedLine(fd, kMaxIpcFrameBytes);
    close(fd);
    res.ok = !res.response.empty();
    if (!res.ok) res.error = "empty daemon response";
    return res;
#else
    (void)abstract_name;
    (void)payload_json;
    (void)timeout_ms;
    res.err_no = ENOSYS;
    res.error = "unix sockets unavailable on host";
    return res;
#endif
}

bool ProbeDaemonSocket(std::string_view abstract_name) {
    auto res = SendIpcRequest(abstract_name, "{\"cmd\":\"ping\"}", 250);
    return res.ok;
}

} // namespace splicer::daemon
