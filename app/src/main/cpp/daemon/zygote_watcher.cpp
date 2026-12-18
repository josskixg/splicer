#include "daemon/zygote_watcher.hpp"

#include <algorithm>
#include <cctype>
#include <cstring>
#include <fstream>
#include <sstream>

#if defined(__linux__) || defined(__ANDROID__)
#include <dirent.h>
#include <linux/cn_proc.h>
#include <linux/connector.h>
#include <linux/netlink.h>
#include <poll.h>
#include <sys/socket.h>
#include <unistd.h>
#endif

namespace splicer::daemon {

namespace {

bool IsNumericName(const char* name) {
    if (!name || !name[0]) return false;
    for (const char* p = name; *p; ++p) {
        if (!std::isdigit(static_cast<unsigned char>(*p))) return false;
    }
    return true;
}

bool MatchesArmed(std::string_view cmd, const std::vector<std::string>& armed) {
    for (const auto& pkg : armed) {
        if (!pkg.empty() && cmd == pkg) return true;
    }
    return false;
}

#if defined(__linux__) || defined(__ANDROID__)
std::string WaitResolveCmdline(int pid, int max_tries = 12) {
    for (int i = 0; i < max_tries; ++i) {
        std::string cmd = ReadProcessCmdline(pid);
        if (!cmd.empty() && cmd != "zygote" && cmd != "zygote64" && cmd != "<pre-initialized>") {
            return cmd;
        }
        usleep(4000);
    }
    return ReadProcessCmdline(pid);
}
#endif

} // namespace

std::string ReadProcessCmdline(int pid) {
    if (pid <= 0) return {};
    std::ifstream ifs("/proc/" + std::to_string(pid) + "/cmdline", std::ios::binary);
    if (!ifs.is_open()) return {};
    std::string raw;
    std::getline(ifs, raw, '\0');
    while (!raw.empty() && (raw.back() == '\n' || raw.back() == '\r' || raw.back() == ' ')) {
        raw.pop_back();
    }
    return raw;
}

int ReadProcessUid(int pid) {
    if (pid <= 0) return -1;
    std::ifstream ifs("/proc/" + std::to_string(pid) + "/status");
    if (!ifs.is_open()) return -1;
    std::string line;
    while (std::getline(ifs, line)) {
        if (line.rfind("Uid:", 0) == 0) {
            std::istringstream iss(line.substr(4));
            int uid = -1;
            if (iss >> uid) return uid;
            break;
        }
    }
    return -1;
}

std::vector<RunningProcessInfo> EnumerateRunningProcesses(size_t max_entries) {
    std::vector<RunningProcessInfo> out;
#if defined(__linux__) || defined(__ANDROID__)
    DIR* dir = opendir("/proc");
    if (!dir) return out;
    while (dirent* ent = readdir(dir)) {
        if (!IsNumericName(ent->d_name)) continue;
        int pid = std::atoi(ent->d_name);
        if (pid <= 1) continue;
        std::string cmd = ReadProcessCmdline(pid);
        if (cmd.empty() || cmd[0] == '[') continue;
        RunningProcessInfo info;
        info.pid = pid;
        info.uid = ReadProcessUid(pid);
        info.package_name = std::move(cmd);
        out.push_back(std::move(info));
        if (out.size() >= max_entries) break;
    }
    closedir(dir);
#else
    (void)max_entries;
#endif
    return out;
}

int FindPidByPackageName(std::string_view package_name) {
    if (package_name.empty()) return -1;
    const auto procs = EnumerateRunningProcesses(512);
    for (const auto& p : procs) {
        if (p.package_name == package_name) return p.pid;
    }
    return -1;
}

ZygoteSpawnWatcher::~ZygoteSpawnWatcher() {
    Close();
}

bool ZygoteSpawnWatcher::OpenNetlink() {
    Close();
#if defined(__linux__) || defined(__ANDROID__)
    int fd = socket(PF_NETLINK, SOCK_DGRAM | SOCK_CLOEXEC, NETLINK_CONNECTOR);
    if (fd < 0) return false;

    sockaddr_nl addr{};
    addr.nl_family = AF_NETLINK;
    addr.nl_pid = static_cast<uint32_t>(getpid());
    addr.nl_groups = CN_IDX_PROC;
    if (bind(fd, reinterpret_cast<const sockaddr*>(&addr), sizeof(addr)) != 0) {
        close(fd);
        return false;
    }

    constexpr size_t kMsgSize = sizeof(nlmsghdr) + sizeof(cn_msg) + sizeof(enum proc_cn_mcast_op);
    alignas(NLMSG_ALIGNTO) unsigned char req_buf[kMsgSize]{};
    auto* hdr = reinterpret_cast<nlmsghdr*>(req_buf);
    hdr->nlmsg_len = static_cast<uint32_t>(kMsgSize);
    hdr->nlmsg_pid = static_cast<uint32_t>(getpid());
    hdr->nlmsg_type = NLMSG_DONE;

    cn_msg cn{};
    cn.id.idx = CN_IDX_PROC;
    cn.id.val = CN_VAL_PROC;
    cn.len = sizeof(enum proc_cn_mcast_op);
    std::memcpy(req_buf + sizeof(nlmsghdr), &cn, sizeof(cn));

    const enum proc_cn_mcast_op op = PROC_CN_MCAST_LISTEN;
    std::memcpy(req_buf + sizeof(nlmsghdr) + sizeof(cn_msg), &op, sizeof(op));

    if (send(fd, req_buf, kMsgSize, 0) != static_cast<ssize_t>(kMsgSize)) {
        close(fd);
        return false;
    }
    nl_fd_ = fd;
    return true;
#else
    return false;
#endif
}

void ZygoteSpawnWatcher::Close() {
#if defined(__linux__) || defined(__ANDROID__)
    if (nl_fd_ >= 0) {
        close(nl_fd_);
        nl_fd_ = -1;
    }
#endif
}

void ZygoteSpawnWatcher::PollOnce(
    const std::vector<std::string>& armed_packages,
    const SpawnCallback& on_match,
    int timeout_ms) {
    if (armed_packages.empty() || !on_match) return;
#if defined(__linux__) || defined(__ANDROID__)
    if (nl_fd_ >= 0) {
        pollfd pfd{nl_fd_, POLLIN, 0};
        if (poll(&pfd, 1, timeout_ms) <= 0) return;

        alignas(NLMSG_ALIGNTO) char buf[4096];
        ssize_t n = recv(nl_fd_, buf, sizeof(buf), 0);
        if (n < static_cast<ssize_t>(sizeof(nlmsghdr) + sizeof(cn_msg) + sizeof(proc_event))) {
            return;
        }
        const auto* nlh = reinterpret_cast<const nlmsghdr*>(buf);
        if (nlh->nlmsg_type == NLMSG_ERROR || nlh->nlmsg_type == NLMSG_NOOP) return;
        const auto* cn = reinterpret_cast<const cn_msg*>(NLMSG_DATA(nlh));
        if (cn->id.idx != CN_IDX_PROC || cn->id.val != CN_VAL_PROC) return;

        const auto* ev = reinterpret_cast<const proc_event*>(cn->data);
        int child_pid = -1;
        int parent_pid = -1;
        if (ev->what == PROC_EVENT_FORK) {
            child_pid = ev->event_data.fork.child_tgid;
            parent_pid = ev->event_data.fork.parent_tgid;
        } else if (ev->what == PROC_EVENT_EXEC) {
            child_pid = ev->event_data.exec.process_tgid;
        }
        if (child_pid > 1) {
            std::string pkg = WaitResolveCmdline(child_pid);
            if (MatchesArmed(pkg, armed_packages)) {
                on_match(SpawnEvent{child_pid, parent_pid, std::move(pkg), "cn_proc"});
            }
        }
        return;
    }

    // Fallback: bounded /proc snapshot diffing.
    usleep(static_cast<useconds_t>(std::max(50, timeout_ms) * 1000));
    auto procs = EnumerateRunningProcesses(256);
    std::vector<int> current_pids;
    current_pids.reserve(procs.size());
    for (const auto& p : procs) {
        current_pids.push_back(p.pid);
        bool seen = std::find(seen_pids_.begin(), seen_pids_.end(), p.pid) != seen_pids_.end();
        if (!seen && MatchesArmed(p.package_name, armed_packages)) {
            on_match(SpawnEvent{p.pid, 0, p.package_name, "proc_poll"});
        }
    }
    seen_pids_ = std::move(current_pids);
#else
    (void)timeout_ms;
#endif
}

} // namespace splicer::daemon
