#include "mcp/mcp_loopback_server.hpp"

#include <algorithm>
#include <atomic>
#include <cctype>
#include <cstdlib>
#include <mutex>
#include <sstream>
#include <string_view>
#include <thread>
#include <vector>

#include "common/hex_json.hpp"
#include "mcp/mcp_protocol.hpp"

#if defined(__unix__) || defined(__ANDROID__)
#include <arpa/inet.h>
#include <netinet/in.h>
#include <poll.h>
#include <sys/socket.h>
#include <unistd.h>
#endif

namespace splicer {

namespace {

struct ServerControlState {
    mutable std::mutex mu;
    std::atomic<bool> running{false};
    int listen_fd = -1;
    uint16_t port = 27182;
    std::string api_key;
    uint64_t total_requests = 0;
    uint64_t rejected_auth = 0;
    std::string last_error;
    std::vector<std::string> recent_logs;
    std::thread worker;
};

ServerControlState& Ctrl() {
    static ServerControlState st;
    return st;
}

std::string TrimAscii(std::string_view sv) {
    size_t a = 0;
    while (a < sv.size() && std::isspace(static_cast<unsigned char>(sv[a]))) ++a;
    size_t b = sv.size();
    while (b > a && std::isspace(static_cast<unsigned char>(sv[b - 1]))) --b;
    return std::string(sv.substr(a, b - a));
}

std::string ToLowerAscii(std::string_view sv) {
    std::string out(sv.size(), '\0');
    for (size_t i = 0; i < sv.size(); ++i) {
        out[i] = static_cast<char>(std::tolower(static_cast<unsigned char>(sv[i])));
    }
    return out;
}

} // namespace

McpLoopbackServer& McpLoopbackServer::Instance() {
    static McpLoopbackServer srv;
    return srv;
}

McpLoopbackServer::~McpLoopbackServer() {
    Stop();
}

void McpLoopbackServer::AppendAccessLog(std::string entry) {
    auto& st = Ctrl();
    std::lock_guard<std::mutex> lock(st.mu);
    st.recent_logs.push_back(std::move(entry));
    if (st.recent_logs.size() > 40) {
        st.recent_logs.erase(st.recent_logs.begin());
    }
}

bool McpLoopbackServer::Start(uint16_t port, std::string api_key) {
#if defined(__unix__) || defined(__ANDROID__)
    Stop();
    auto& st = Ctrl();
    if (api_key.size() < 16) {
        std::lock_guard<std::mutex> lock(st.mu);
        st.last_error = "API key must be at least 16 characters";
        return false;
    }

    int fd = socket(AF_INET, SOCK_STREAM, 0);
    if (fd < 0) {
        std::lock_guard<std::mutex> lock(st.mu);
        st.last_error = "socket(AF_INET) failed";
        return false;
    }

    int yes = 1;
    setsockopt(fd, SOL_SOCKET, SO_REUSEADDR, &yes, sizeof(yes));

    sockaddr_in addr{};
    addr.sin_family = AF_INET;
    addr.sin_addr.s_addr = htonl(INADDR_LOOPBACK); // Strict 127.0.0.1 bind
    addr.sin_port = htons(port);

    if (bind(fd, reinterpret_cast<sockaddr*>(&addr), sizeof(addr)) != 0) {
        close(fd);
        std::lock_guard<std::mutex> lock(st.mu);
        st.last_error = "bind(127.0.0.1:" + std::to_string(port) + ") failed";
        return false;
    }

    if (listen(fd, 8) != 0) {
        close(fd);
        std::lock_guard<std::mutex> lock(st.mu);
        st.last_error = "listen() failed";
        return false;
    }

    {
        std::lock_guard<std::mutex> lock(st.mu);
        st.listen_fd = fd;
        st.port = port;
        st.api_key = std::move(api_key);
        st.last_error.clear();
        st.running.store(true);
        st.recent_logs.push_back("Bound strictly to 127.0.0.1:" + std::to_string(port) + " (/mcp)");
        st.worker = std::thread([this, fd]() { AcceptLoop(fd); });
    }
    return true;
#else
    (void)port;
    (void)api_key;
    return false;
#endif
}

void McpLoopbackServer::Stop() {
#if defined(__unix__) || defined(__ANDROID__)
    auto& st = Ctrl();
    st.running.store(false);
    int fd_to_close = -1;
    std::thread worker_to_join;
    {
        std::lock_guard<std::mutex> lock(st.mu);
        fd_to_close = st.listen_fd;
        st.listen_fd = -1;
        if (st.worker.joinable()) worker_to_join = std::move(st.worker);
    }
    if (fd_to_close >= 0) {
        shutdown(fd_to_close, SHUT_RDWR);
        close(fd_to_close);
    }
    if (worker_to_join.joinable()) worker_to_join.join();
#endif
}

void McpLoopbackServer::AcceptLoop(int listen_fd) {
#if defined(__unix__) || defined(__ANDROID__)
    auto& st = Ctrl();
    while (st.running.load()) {
        pollfd pfd{};
        pfd.fd = listen_fd;
        pfd.events = POLLIN;
        if (poll(&pfd, 1, 250) <= 0 || (pfd.revents & POLLIN) == 0) continue;

        sockaddr_in client_addr{};
        socklen_t client_len = sizeof(client_addr);
        int client_fd = accept(listen_fd, reinterpret_cast<sockaddr*>(&client_addr), &client_len);
        if (client_fd < 0) continue;

        HandleClient(client_fd);
        close(client_fd);
    }
#else
    (void)listen_fd;
#endif
}

void McpLoopbackServer::HandleClient(int client_fd) {
#if defined(__unix__) || defined(__ANDROID__)
    auto& st = Ctrl();
    timeval tv{2, 0};
    setsockopt(client_fd, SOL_SOCKET, SO_RCVTIMEO, &tv, sizeof(tv));
    setsockopt(client_fd, SOL_SOCKET, SO_SNDTIMEO, &tv, sizeof(tv));

    std::string raw;
    raw.reserve(4096);
    char buf[2048];
    size_t header_end = std::string::npos;
    size_t content_length = 0;

    while (raw.size() < 65536) {
        ssize_t n = recv(client_fd, buf, sizeof(buf), 0);
        if (n <= 0) break;
        raw.append(buf, static_cast<size_t>(n));
        if (header_end == std::string::npos) {
            header_end = raw.find("\r\n\r\n");
            if (header_end != std::string::npos) {
                std::string_view hdrs(raw.data(), header_end);
                size_t pos = 0;
                while (pos < hdrs.size()) {
                    size_t nl = hdrs.find("\r\n", pos);
                    std::string_view line = (nl == std::string::npos)
                                                ? hdrs.substr(pos)
                                                : hdrs.substr(pos, nl - pos);
                    pos = (nl == std::string::npos) ? hdrs.size() : nl + 2;
                    size_t colon = line.find(':');
                    if (colon != std::string_view::npos &&
                        ToLowerAscii(line.substr(0, colon)) == "content-length") {
                        const uint64_t parsed = std::strtoull(TrimAscii(line.substr(colon + 1)).c_str(), nullptr, 10);
                        content_length = static_cast<size_t>(std::min<uint64_t>(parsed, 65536ULL));
                    }
                }
            }
        }
        if (header_end != std::string::npos && raw.size() >= header_end + 4 + content_length) {
            break;
        }
    }
    if (header_end == std::string::npos) return;

    std::string_view headers(raw.data(), header_end);
    std::string_view body(raw.data() + header_end + 4,
                          std::min(content_length, raw.size() - header_end - 4));
    size_t req_end = headers.find("\r\n");
    std::string_view req_line = (req_end == std::string_view::npos) ? headers : headers.substr(0, req_end);

    std::string provided_key;
    size_t pos = (req_end == std::string_view::npos) ? headers.size() : req_end + 2;
    while (pos < headers.size()) {
        size_t nl = headers.find("\r\n", pos);
        std::string_view line = (nl == std::string_view::npos) ? headers.substr(pos) : headers.substr(pos, nl - pos);
        pos = (nl == std::string_view::npos) ? headers.size() : nl + 2;
        size_t colon = line.find(':');
        if (colon != std::string_view::npos && ToLowerAscii(line.substr(0, colon)) == "x-api-key") {
            provided_key = TrimAscii(line.substr(colon + 1));
        }
    }

    auto send_http = [client_fd](int status, const char* reason, std::string_view payload) {
        std::ostringstream resp;
        resp << "HTTP/1.1 " << status << ' ' << reason << "\r\n"
             << "Content-Type: application/json\r\nConnection: close\r\n"
             << "Content-Length: " << payload.size() << "\r\n\r\n" << payload;
        const std::string wire = resp.str();
        size_t sent = 0;
        while (sent < wire.size()) {
            const ssize_t n = send(client_fd, wire.data() + sent, wire.size() - sent, MSG_NOSIGNAL);
            if (n <= 0) break;
            sent += static_cast<size_t>(n);
        }
    };

    std::string expected_key;
    {
        std::lock_guard<std::mutex> lock(st.mu);
        ++st.total_requests;
        expected_key = st.api_key;
    }

    if (req_line.rfind("POST /mcp ", 0) != 0) {
        AppendAccessLog("404 " + std::string(req_line));
        send_http(404, "Not Found", "{\"error\":\"Use POST /mcp\"}");
        return;
    }
    if (!ConstantTimeEquals(provided_key, expected_key)) {
        {
            std::lock_guard<std::mutex> lock(st.mu);
            ++st.rejected_auth;
        }
        AppendAccessLog("401 Unauthorized POST /mcp (invalid X-Api-Key)");
        send_http(401, "Unauthorized", "{\"error\":\"Invalid or missing X-Api-Key\"}");
        return;
    }

    const std::string method = ExtractJsonStringField(body, "method");
    AppendAccessLog("200 POST /mcp method=" + (method.empty() ? "?" : method));
    send_http(200, "OK", DispatchMcpJsonRpc(body));
#else
    (void)client_fd;
#endif
}

std::string McpLoopbackServer::GetStateJson() const {
    auto& st = Ctrl();
    std::lock_guard<std::mutex> lock(st.mu);
    std::ostringstream oss;
    oss << "{"
        << "\"running\":" << (st.running.load() ? "true" : "false") << ','
        << "\"bindAddress\":\"127.0.0.1\","
        << "\"port\":" << st.port << ','
        << "\"totalRequests\":" << st.total_requests << ','
        << "\"rejectedAuth\":" << st.rejected_auth << ','
        << "\"lastError\":\"" << JsonEscape(st.last_error) << "\","
        << "\"logs\":[";
    for (size_t i = 0; i < st.recent_logs.size(); ++i) {
        if (i > 0) oss << ',';
        oss << '"' << JsonEscape(st.recent_logs[i]) << '"';
    }
    oss << "]}";
    return oss.str();
}

} // namespace splicer
