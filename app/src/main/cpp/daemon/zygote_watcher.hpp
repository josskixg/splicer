#pragma once

#include <atomic>
#include <cstdint>
#include <functional>
#include <string>
#include <string_view>
#include <vector>

namespace splicer::daemon {

struct RunningProcessInfo {
    int pid = 0;
    int uid = 0;
    std::string package_name;
};

struct SpawnEvent {
    int pid = 0;
    int ppid = 0;
    std::string package_name;
    std::string source; // "cn_proc" or "proc_poll"
};

using SpawnCallback = std::function<void(const SpawnEvent& ev)>;

/**
 * Pure /proc inspection helpers for enumerating running Android processes.
 */
std::string ReadProcessCmdline(int pid);
int ReadProcessUid(int pid);
std::vector<RunningProcessInfo> EnumerateRunningProcesses(size_t max_entries = 128);
int FindPidByPackageName(std::string_view package_name);

/**
 * Dual Spawn Watcher: uses Linux CN_PROC Netlink (PROC_CN_MCAST_LISTEN) to catch
 * Zygote64/Zygote32 forks early, falling back to bounded /proc polling when CN_PROC
 * is unavailable on the kernel.
 */
class ZygoteSpawnWatcher {
public:
    ZygoteSpawnWatcher() = default;
    ~ZygoteSpawnWatcher();

    ZygoteSpawnWatcher(const ZygoteSpawnWatcher&) = delete;
    ZygoteSpawnWatcher& operator=(const ZygoteSpawnWatcher&) = delete;

    bool OpenNetlink();
    void Close();

    bool IsNetlinkActive() const { return nl_fd_ >= 0; }
    std::string BackendName() const { return nl_fd_ >= 0 ? "cn_proc" : "proc_poll"; }

    /**
     * Polls for a single batch of spawn events matching any armed package name.
     */
    void PollOnce(
        const std::vector<std::string>& armed_packages,
        const SpawnCallback& on_match,
        int timeout_ms = 200);

private:
    int nl_fd_ = -1;
    std::vector<int> seen_pids_;
};

} // namespace splicer::daemon
