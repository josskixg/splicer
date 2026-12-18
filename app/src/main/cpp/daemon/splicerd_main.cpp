#include <atomic>
#include <csignal>
#include <cstdio>
#include <cstdlib>
#include <deque>
#include <fstream>
#include <mutex>
#include <sstream>
#include <string>
#include <thread>
#include <vector>

#include "common/hex_json.hpp"
#include "daemon/ipc_protocol.hpp"
#include "daemon/zygote_watcher.hpp"
#include "mcp/mcp_protocol.hpp"
#include "system/proc_maps.hpp"

#if defined(__unix__) || defined(__ANDROID__)
#include <unistd.h>
#endif

namespace {

std::atomic<bool> g_running{true};

void HandleSignal(int) {
    g_running.store(false);
}

class DaemonState {
public:
    void AppendLog(std::string entry) {
        std::lock_guard<std::mutex> lock(mu_);
        logs_.push_back(std::move(entry));
        while (logs_.size() > 64) logs_.pop_front();
    }

    void AddWatch(const std::string& pkg) {
        if (pkg.empty()) return;
        std::lock_guard<std::mutex> lock(mu_);
        for (const auto& existing : watched_packages_) {
            if (existing == pkg) return;
        }
        watched_packages_.push_back(pkg);
    }

    bool RemoveWatch(const std::string& pkg) {
        std::lock_guard<std::mutex> lock(mu_);
        for (auto it = watched_packages_.begin(); it != watched_packages_.end(); ++it) {
            if (*it == pkg) {
                watched_packages_.erase(it);
                return true;
            }
        }
        return false;
    }

    std::vector<std::string> WatchedSnapshot() const {
        std::lock_guard<std::mutex> lock(mu_);
        return watched_packages_;
    }

    std::string SerializeStatusJson(const std::string& watcher_backend) const {
        std::lock_guard<std::mutex> lock(mu_);
        std::ostringstream oss;
        oss << "{\"ok\":true,\"daemon\":\"splicerd\",\"version\":\"0.1.0\","
            << "\"pid\":" <<
#if defined(__unix__) || defined(__ANDROID__)
            static_cast<int>(getpid())
#else
            0
#endif
            << ",\"uid\":" <<
#if defined(__unix__) || defined(__ANDROID__)
            static_cast<int>(getuid())
#else
            0
#endif
            << ",\"watcherBackend\":\"" << splicer::JsonEscape(watcher_backend) << "\","
            << "\"watchedCount\":" << watched_packages_.size() << ","
            << "\"watched\":[";
        for (size_t i = 0; i < watched_packages_.size(); ++i) {
            if (i > 0) oss << ',';
            oss << "\"" << splicer::JsonEscape(watched_packages_[i]) << "\"";
        }
        oss << "],\"crossProcessInject\":\"GATED\"}";
        return oss.str();
    }

    std::string SerializeLogsJson() const {
        std::lock_guard<std::mutex> lock(mu_);
        std::ostringstream oss;
        oss << "{\"ok\":true,\"logs\":[";
        for (size_t i = 0; i < logs_.size(); ++i) {
            if (i > 0) oss << ',';
            oss << "\"" << splicer::JsonEscape(logs_[i]) << "\"";
        }
        oss << "]}";
        return oss.str();
    }

private:
    mutable std::mutex mu_;
    std::vector<std::string> watched_packages_;
    std::deque<std::string> logs_;
};

std::string SerializeProcessesJson(size_t max_entries) {
    const auto procs = splicer::daemon::EnumerateRunningProcesses(max_entries);
    std::ostringstream oss;
    oss << "{\"ok\":true,\"count\":" << procs.size() << ",\"processes\":[";
    for (size_t i = 0; i < procs.size(); ++i) {
        if (i > 0) oss << ',';
        oss << "{\"pid\":" << procs[i].pid
            << ",\"uid\":" << procs[i].uid
            << ",\"package\":\"" << splicer::JsonEscape(procs[i].package_name) << "\"}";
    }
    oss << "]}";
    return oss.str();
}

std::string InspectRemoteMapsReadOnly(int pid) {
    if (pid <= 1) return "{\"ok\":false,\"error\":\"invalid pid\"}";
    std::ifstream ifs("/proc/" + std::to_string(pid) + "/maps");
    if (!ifs.is_open()) {
        return "{\"ok\":false,\"error\":\"cannot open /proc/<pid>/maps (check root/SELinux)\"}";
    }
    std::ostringstream raw;
    raw << ifs.rdbuf();
    auto mods = splicer::SummarizeModulesFromMaps(raw.str(), false);
    if (mods.size() > 48) mods.resize(48);

    std::ostringstream oss;
    oss << "{\"ok\":true,\"pid\":" << pid << ",\"count\":" << mods.size() << ",\"modules\":[";
    for (size_t i = 0; i < mods.size(); ++i) {
        if (i > 0) oss << ',';
        oss << "{\"path\":\"" << splicer::JsonEscape(mods[i].path) << "\","
            << "\"base\":\"" << splicer::PtrToHex(mods[i].base) << "\","
            << "\"size\":" << mods[i].total_size << ","
            << "\"executable\":" << (mods[i].has_exec ? "true" : "false") << "}";
    }
    oss << "]}";
    return oss.str();
}

} // namespace

int main(int argc, char** argv) {
    std::signal(SIGINT, HandleSignal);
    std::signal(SIGTERM, HandleSignal);

    DaemonState state;
    uint32_t allowed_uid = 0;
    bool status_once = false;

    for (int i = 1; i < argc; ++i) {
        std::string arg = argv[i];
        if (arg == "--watch" && i + 1 < argc) {
            state.AddWatch(argv[++i]);
        } else if (arg == "--allow-uid" && i + 1 < argc) {
            allowed_uid = static_cast<uint32_t>(std::strtoul(argv[++i], nullptr, 10));
        } else if (arg == "--status") {
            status_once = true;
        }
    }

    if (status_once) {
        auto res = splicer::daemon::SendIpcRequest(
            splicer::daemon::kControlSocketName, "{\"cmd\":\"status\"}", 1000);
        if (res.ok) {
            std::printf("%s\n", res.response.c_str());
            return 0;
        }
        std::fprintf(stderr, "splicerd not running: %s\n", res.error.c_str());
        return 1;
    }

    splicer::daemon::AbstractIpcServer server;
    if (!server.Bind(splicer::daemon::kControlSocketName, allowed_uid)) {
        std::fprintf(stderr, "splicerd failed to bind @%s (errno=%d)\n",
                     splicer::daemon::kControlSocketName, server.LastError());
        return 2;
    }

    splicer::daemon::ZygoteSpawnWatcher watcher;
    watcher.OpenNetlink();
    const std::string backend = watcher.BackendName();
    state.AppendLog("splicerd v0.1.0 started; watcher=" + backend);

    std::thread watch_thread([&]() {
        while (g_running.load()) {
            auto armed = state.WatchedSnapshot();
            if (armed.empty()) {
                std::this_thread::sleep_for(std::chrono::milliseconds(200));
                continue;
            }
            watcher.PollOnce(armed, [&](const splicer::daemon::SpawnEvent& ev) {
                state.AppendLog(
                    "spawn(" + ev.source + "): " + ev.package_name +
                    " pid=" + std::to_string(ev.pid));
            }, 250);
        }
    });

    while (g_running.load()) {
        server.AcceptOnce([&](std::string_view req, const splicer::daemon::IpcPeerInfo& peer) {
            const std::string cmd = splicer::ExtractJsonStringField(req, "cmd");
            const std::string pkg = splicer::ExtractJsonStringField(req, "package");
            if (cmd == "ping") return std::string("{\"ok\":true,\"pong\":true}");
            if (cmd == "status") return state.SerializeStatusJson(backend);
            if (cmd == "list_processes") return SerializeProcessesJson(64);
            if (cmd == "watch_add") {
                state.AddWatch(pkg);
                state.AppendLog("watch_add " + pkg + " by uid=" + std::to_string(peer.uid));
                return state.SerializeStatusJson(backend);
            }
            if (cmd == "watch_remove") {
                bool removed = state.RemoveWatch(pkg);
                return std::string("{\"ok\":") + (removed ? "true" : "false") + "}";
            }
            if (cmd == "inspect_maps") {
                int pid = splicer::daemon::FindPidByPackageName(pkg);
                return InspectRemoteMapsReadOnly(pid);
            }
            if (cmd == "read_log") return state.SerializeLogsJson();
            if (cmd == "shutdown") {
                g_running.store(false);
                return std::string("{\"ok\":true,\"stopping\":true}");
            }
            return std::string("{\"ok\":false,\"error\":\"unknown command: ") +
                   splicer::JsonEscape(cmd) + "\"}";
        }, 250);
    }

    watcher.Close();
    if (watch_thread.joinable()) watch_thread.join();
    server.Close();
    return 0;
}
