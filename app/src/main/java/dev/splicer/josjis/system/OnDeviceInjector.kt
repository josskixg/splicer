package dev.splicer.josjis.system

import java.io.File

/**
 * On-device `frida-inject` / `florida-inject` controller (`-f <pkg>` / `-p <pid>` + `-s <bundle.js>`).
 */
internal object OnDeviceInjector {

    private val pkgRegex = Regex("^[a-zA-Z0-9._]+$")

    @Volatile
    private var activeHandle: PrivilegedProcessHandle? = null

    fun buildAdbInjectCommand(
        localBinPath: String,
        localBundlePath: String,
        packageName: String
    ): String {
        val safePkg = packageName.lowercase().replace(Regex("[^a-z0-9._-]+"), "_").take(50).ifEmpty { "target" }
        val remoteBin = "/data/local/tmp/rt_inject_cli"
        val remoteJs = "/data/local/tmp/ws_${safePkg}_bundle.js"
        return "adb push \"$localBinPath\" $remoteBin && " +
            "adb push \"$localBundlePath\" $remoteJs && " +
            "adb shell \"chmod 755 $remoteBin && restorecon $remoteBin $remoteJs 2>/dev/null || true; " +
            "PID=\$(pidof $packageName 2>/dev/null | awk '{print \$1}'); " +
            "if [ -n \\\"\$PID\\\" ]; then $remoteBin -p \\\"\$PID\\\" -s $remoteJs; " +
            "else $remoteBin -f $packageName -s $remoteJs; fi\""
    }

    internal fun buildSelinuxStageCommands(
        localBinPath: String,
        remoteBin: String,
        localBundlePath: String? = null,
        remoteJs: String? = null
    ): String = buildString {
        append("cat \"").append(localBinPath).append("\" > \"").append(remoteBin).append(".tmp\" && ")
        append("mv -f \"").append(remoteBin).append(".tmp\" \"").append(remoteBin).append("\" && ")
        append("chown 0:2000 \"").append(remoteBin).append("\" 2>/dev/null || true; ")
        append("chmod 0755 \"").append(remoteBin).append("\" || exit 12\n")
        append("chcon u:object_r:system_file:s0 \"").append(remoteBin).append("\" 2>/dev/null || ")
        append("restorecon \"").append(remoteBin).append("\" 2>/dev/null || true\n")
        if (localBundlePath != null && remoteJs != null) {
            append("cat \"").append(localBundlePath).append("\" > \"").append(remoteJs).append(".tmp\" && ")
            append("mv -f \"").append(remoteJs).append(".tmp\" \"").append(remoteJs).append("\" && ")
            append("chown 0:2000 \"").append(remoteJs).append("\" 2>/dev/null || true; ")
            append("chmod 0644 \"").append(remoteJs).append("\" || exit 13\n")
            append("chcon u:object_r:shell_data_file:s0 \"").append(remoteJs).append("\" 2>/dev/null || ")
            append("restorecon \"").append(remoteJs).append("\" 2>/dev/null || true\n")
        }
    }

    fun startPrivilegedInjection(
        injectBin: File,
        bundleFile: File,
        packageName: String,
        suFound: Boolean,
        suPath: String,
        onLogLine: (String) -> Unit,
        onExit: (Int) -> Unit
    ): Result<Unit> {
        if (!pkgRegex.matches(packageName)) {
            return Result.failure(IllegalArgumentException("Invalid target package name"))
        }
        if (!injectBin.exists()) {
            return Result.failure(IllegalStateException("Injector binary not installed"))
        }
        if (!bundleFile.exists()) {
            return Result.failure(IllegalStateException("Script bundle file missing"))
        }
        stopInjection(canExecShell = true, suFound = suFound, suPath = suPath)

        val safePkg = packageName.lowercase().replace(Regex("[^a-z0-9._-]+"), "_").take(50).ifEmpty { "target" }
        val remoteBin = "/data/local/tmp/${injectBin.name}"
        val remoteJs = "/data/local/tmp/ws_${safePkg}_bundle.js"

        val (binOk, binMsg) = PrivilegedShell.stageFileToTmp(
            localFile = injectBin,
            remotePath = remoteBin,
            modeOctal = "0755",
            selinuxType = "system_file",
            suFound = suFound,
            suPath = suPath
        )
        if (!binOk) return Result.failure(IllegalStateException(binMsg))

        val (jsOk, jsMsg) = PrivilegedShell.stageFileToTmp(
            localFile = bundleFile,
            remotePath = remoteJs,
            modeOctal = "0644",
            selinuxType = "shell_data_file",
            suFound = suFound,
            suPath = suPath
        )
        if (!jsOk) return Result.failure(IllegalStateException(jsMsg))

        val script = buildString {
            append("PID=\$(pidof ").append(packageName).append(" 2>/dev/null | awk '{print \$1}')\n")
            append("if [ -n \"\$PID\" ]; then\n")
            append("  exec \"").append(remoteBin).append("\" -p \"\$PID\" -s \"").append(remoteJs).append("\"\n")
            append("else\n")
            append("  exec \"").append(remoteBin).append("\" -f \"").append(packageName).append("\" -s \"").append(remoteJs).append("\"\n")
            append("fi\n")
        }

        val res = PrivilegedShell.startStreamingScript(
            script = script,
            suFound = suFound,
            suPath = suPath,
            onLogLine = { line ->
                onLogLine(line)
                val lower = line.lowercase()
                if (lower.contains("avc: denied") ||
                    lower.contains("permission denied") ||
                    lower.contains("unable to access process")
                ) {
                    onLogLine("[hint] Check root/Shizuku UID 0, SELinux policy, or target process state")
                }
            },
            onExit = { code ->
                activeHandle = null
                onExit(code)
            }
        )
        res.onSuccess { activeHandle = it }
        return res.map { }
    }

    fun stopInjection(canExecShell: Boolean, suFound: Boolean = false, suPath: String = "") {
        val prev = activeHandle
        activeHandle = null
        runCatching { prev?.destroy() }
        if (canExecShell) {
            PrivilegedShell.execScript(
                script = "for p in \$(pidof rt_inject_cli 2>/dev/null); do kill -9 \$p 2>/dev/null; done\nexit 0\n",
                timeoutSec = 2,
                suFound = suFound,
                suPath = suPath
            )
        }
    }
}
