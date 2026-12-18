package dev.splicer.josjis.system

import android.content.Context
import android.net.Uri
import android.os.Build
import dev.splicer.josjis.domain.FrameworkItemState
import dev.splicer.josjis.domain.FrameworkKind
import dev.splicer.josjis.domain.GadgetMode
import dev.splicer.josjis.domain.LogCategory
import dev.splicer.josjis.domain.MiniJson
import dev.splicer.josjis.domain.SavedScriptItem
import dev.splicer.josjis.domain.SplicerLogHub
import dev.splicer.josjis.domain.UnifiedScriptCompiler
import dev.splicer.josjis.domain.buildGadgetConfigJson
import dev.splicer.josjis.nativebridge.NativeCoreGateway
import java.io.File
import java.io.FileOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets

class RuntimeFrameworkManager(
    private val context: Context,
    private val gateway: NativeCoreGateway
) {
    private val rtDir = LauncherAliasController.migrateLegacyDir(
        File(context.filesDir, "splicer_rt"),
        File(context.filesDir, "ws_rt")
    )
    private val stateFile = File(rtDir, "frameworks_state.json")

    fun loadAll(canExecShell: Boolean, suFound: Boolean = false, suPath: String = ""): List<FrameworkItemState> {
        if (!rtDir.exists()) rtDir.mkdirs()
        val persisted = readPersistedMap()
        return FrameworkKind.entries.map { kind ->
            val saved = persisted[kind.id] as? Map<*, *>
            val binFile = File(rtDir, kind.stealthFileName)
            val elfInfo = if (binFile.exists()) RuntimeArchiveUnpacker.inspectElfHeader(binFile) else null
            val installed = elfInfo?.ok == true && (elfInfo.isSharedLib == kind.isSharedLib)
            val port = (saved?.get("port") as? Number)?.toInt() ?: 27042
            val pid = if (!kind.isSharedLib && canExecShell && installed) {
                probeRemotePid(kind.stealthFileName, port, suFound, suPath)
            } else 0
            FrameworkItemState(
                kind = kind,
                installed = installed,
                enabled = (saved?.get("enabled") as? Boolean ?: false) && installed,
                running = pid > 0,
                installedVersion = saved?.get("installedVersion") as? String ?: "",
                targetVersionInput = (saved?.get("targetVersionInput") as? String)?.ifBlank { "latest" } ?: "latest",
                customUrl = saved?.get("customUrl") as? String ?: "",
                binarySizeBytes = if (installed) binFile.length() else 0L,
                elfArchLabel = elfInfo?.archLabel.orEmpty(),
                listenPort = port,
                pid = pid,
                gadgetMode = GadgetMode.fromId(saved?.get("gadgetMode") as? String ?: "script"),
                lastStatus = saved?.get("lastStatus") as? String ?: ""
            )
        }
    }

    fun savePreferences(items: List<FrameworkItemState>) {
        if (!rtDir.exists()) rtDir.mkdirs()
        val sb = StringBuilder("{\n")
        items.forEachIndexed { idx, item ->
            sb.append("  \"").append(item.kind.id).append("\": {")
            sb.append("\"enabled\":").append(item.enabled).append(',')
            sb.append("\"installedVersion\":\"").append(esc(item.installedVersion)).append("\",")
            sb.append("\"targetVersionInput\":\"").append(esc(item.targetVersionInput)).append("\",")
            sb.append("\"customUrl\":\"").append(esc(item.customUrl)).append("\",")
            sb.append("\"port\":").append(item.listenPort).append(',')
            sb.append("\"gadgetMode\":\"").append(item.gadgetMode.id).append("\",")
            sb.append("\"lastStatus\":\"").append(esc(item.lastStatus)).append("\"")
            sb.append("}")
            if (idx < items.lastIndex) sb.append(",")
            sb.append("\n")
        }
        sb.append("}\n")
        runCatching { stateFile.writeText(sb.toString(), StandardCharsets.UTF_8) }
    }

    fun downloadAndInstall(
        item: FrameworkItemState,
        onProgress: (String) -> Unit
    ): Pair<Boolean, FrameworkItemState> {
        if (!rtDir.exists()) rtDir.mkdirs()
        val arch = currentFridaArch()
        val resolved = FrameworkDownloadClient.resolveDownloadTarget(item, arch, onProgress)
        if (resolved.url.isBlank()) {
            return false to item.copy(
                busy = false,
                progressText = "",
                lastStatus = resolved.error.ifBlank { "Could not resolve download URL for ${item.kind.title} ($arch)" }
            )
        }

        val urlStr = resolved.url
        val verTag = resolved.tag
        val tmpArchive = File(rtDir, "${item.kind.stealthFileName}.dl.tmp")
        if (tmpArchive.exists()) tmpArchive.delete()

        val dlErr = FrameworkDownloadClient.streamUrlToFile(urlStr, tmpArchive, onProgress)
        if (dlErr != null) {
            tmpArchive.delete()
            return false to item.copy(busy = false, progressText = "", lastStatus = dlErr)
        }

        onProgress("Unpacking & verifying ELF ($arch)...")
        val dest = File(rtDir, item.kind.stealthFileName)
        val unpack = RuntimeArchiveUnpacker.unpackAndVerifyElf(tmpArchive, dest, gateway, expectSharedLib = item.kind.isSharedLib)
        tmpArchive.delete()

        return if (unpack.ok) {
            true to item.copy(
                installed = true,
                enabled = true,
                installedVersion = verTag,
                binarySizeBytes = unpack.sizeBytes,
                elfArchLabel = unpack.archLabel,
                busy = false,
                progressText = "",
                lastStatus = "Installed $verTag (${unpack.archLabel})"
            )
        } else {
            false to item.copy(busy = false, progressText = "", lastStatus = unpack.detail)
        }
    }

    fun importFromUri(item: FrameworkItemState, rawUri: String): Pair<Boolean, FrameworkItemState> {
        if (!rtDir.exists()) rtDir.mkdirs()
        val tmp = File(rtDir, "${item.kind.stealthFileName}.imp.tmp")
        val copied = runCatching {
            val uri = Uri.parse(rawUri)
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tmp).use { out -> input.copyTo(out, 16384) }
                true
            } ?: false
        }.getOrElse { false }

        if (!copied || !tmp.exists()) {
            tmp.delete()
            return false to item.copy(lastStatus = "Failed to read selected archive")
        }

        val dest = File(rtDir, item.kind.stealthFileName)
        val unpack = RuntimeArchiveUnpacker.unpackAndVerifyElf(tmp, dest, gateway, expectSharedLib = item.kind.isSharedLib)
        tmp.delete()

        return if (unpack.ok) {
            true to item.copy(
                installed = true,
                enabled = true,
                installedVersion = "local-import",
                binarySizeBytes = unpack.sizeBytes,
                elfArchLabel = unpack.archLabel,
                lastStatus = "Imported local ELF (${unpack.archLabel})"
            )
        } else {
            false to item.copy(lastStatus = unpack.detail)
        }
    }

    fun startServer(
        item: FrameworkItemState,
        canExecShell: Boolean,
        suFound: Boolean = false,
        suPath: String = ""
    ): Pair<Boolean, FrameworkItemState> {
        val bin = File(rtDir, item.kind.stealthFileName)
        if (!bin.exists()) return false to item.copy(lastStatus = "${item.kind.title} not installed")
        if (item.kind.isSharedLib) return false to item.copy(lastStatus = "FridaGadget is a shared .so library")
        if (item.kind == FrameworkKind.FRIDA_INJECT) return false to item.copy(lastStatus = "FridaInject runs per-target from Apps -> Inject")

        val remotePath = "/data/local/tmp/${item.kind.stealthFileName}"
        val remoteLog = "${remotePath}.log"
        if (!canExecShell) {
            val cmd = "adb push \"${bin.absolutePath}\" $remotePath && adb shell chmod 755 $remotePath && adb shell \"$remotePath -l 127.0.0.1:${item.listenPort} &\""
            return false to item.copy(
                running = false,
                pid = 0,
                lastStatus = "Root & Shizuku unavailable. Run via ADB: $cmd"
            )
        }

        val name = item.kind.stealthFileName
        val (stagedOk, stageMsg) = PrivilegedShell.stageFileToTmp(
            localFile = bin,
            remotePath = remotePath,
            modeOctal = "0755",
            selinuxType = "system_file",
            suFound = suFound,
            suPath = suPath
        )
        if (!stagedOk) {
            return false to item.copy(running = false, pid = 0, lastStatus = "${item.kind.title} stage failed: $stageMsg")
        }

        val launchScript = buildString {
            append("for p in \$(pidof ").append(name).append(" 2>/dev/null); do kill -9 \$p 2>/dev/null; done\n")
            append("rm -f \"").append(remoteLog).append("\"\n")
            append("nohup \"").append(remotePath).append("\" -l 127.0.0.1:").append(item.listenPort)
            append(" >\"").append(remoteLog).append("\" 2>&1 </dev/null &\n")
            append("exit 0\n")
        }
        val (execCode, execOut) = PrivilegedShell.execScript(launchScript, timeoutSec = 4, suFound = suFound, suPath = suPath)

        var pid = 0
        repeat(10) {
            Thread.sleep(250L)
            pid = probeRemotePid(name, item.listenPort, suFound, suPath)
            if (pid > 0) return@repeat
        }
        if (pid > 0) {
            val msg = "Listening 127.0.0.1:${item.listenPort} (PID $pid)"
            SplicerLogHub.log(LogCategory.DAEMON, "${item.kind.title} $msg")
            return true to item.copy(running = true, pid = pid, lastStatus = msg)
        }
        val (_, tailOut) = PrivilegedShell.execScript(
            "tail -n 8 \"$remoteLog\" 2>/dev/null\nexit 0\n",
            timeoutSec = 2,
            suFound = suFound,
            suPath = suPath
        )
        val errTail = tailOut.ifBlank { execOut }.take(280)
        val failDetail = buildString {
            append("${item.kind.title} failed on 127.0.0.1:${item.listenPort}")
            if (execCode != 0 && execCode != -1) append(" (exit=$execCode)")
            if (errTail.isNotBlank()) append(": $errTail")
            else append(" (no listener output; verify ABI/SELinux or port conflict)")
        }
        SplicerLogHub.log(LogCategory.DAEMON, failDetail)
        return false to item.copy(running = false, pid = 0, lastStatus = failDetail)
    }

    fun stopServer(
        item: FrameworkItemState,
        canExecShell: Boolean,
        suFound: Boolean = false,
        suPath: String = ""
    ): Pair<Boolean, FrameworkItemState> {
        if (canExecShell) {
            val remotePath = "/data/local/tmp/${item.kind.stealthFileName}"
            PrivilegedShell.execScript(
                script = "for p in \$(pidof ${item.kind.stealthFileName} 2>/dev/null); do kill -9 \$p 2>/dev/null; done\n" +
                    "rm -f \"${remotePath}.log\" \"${remotePath}.tmp\"\nexit 0\n",
                timeoutSec = 2,
                suFound = suFound,
                suPath = suPath
            )
        }
        return true to item.copy(running = false, pid = 0, lastStatus = "Server stopped")
    }

    fun deleteFramework(
        item: FrameworkItemState,
        canExecShell: Boolean,
        suFound: Boolean = false,
        suPath: String = ""
    ): FrameworkItemState {
        if (item.running) stopServer(item, canExecShell, suFound, suPath)
        File(rtDir, item.kind.stealthFileName).delete()
        return item.copy(
            installed = false,
            enabled = false,
            running = false,
            installedVersion = "",
            binarySizeBytes = 0L,
            elfArchLabel = "",
            pid = 0,
            lastStatus = "Deleted local runtime files"
        )
    }

    fun writeGadgetBundleFiles(
        item: FrameworkItemState,
        packageName: String,
        scripts: List<SavedScriptItem>,
        jscoreAssets: List<String>
    ): Pair<Boolean, String> {
        if (!rtDir.exists()) rtDir.mkdirs()
        val cfgFile = File(rtDir, "librt_bridge.config.so")
        val configJson = buildGadgetConfigJson(item.gadgetMode, item.listenPort, "librt_bridge.script.so")
        cfgFile.writeText(configJson, StandardCharsets.UTF_8)

        if (item.gadgetMode == GadgetMode.SCRIPT_AUTONOMOUS && scripts.isNotEmpty()) {
            val bundled = UnifiedScriptCompiler.bundleMultiple(
                scripts = scripts,
                jscoreBootstrap = jscoreAssets.getOrElse(0) { "" },
                fridaCompat = jscoreAssets.getOrElse(1) { "" },
                jscoreGlobals = jscoreAssets.getOrElse(2) { "" },
                il2cppBridge = jscoreAssets.getOrElse(3) { "" },
                r2Agent = jscoreAssets.getOrElse(4) { "" }
            )
            if (!bundled.allowed) return false to bundled.reason
            val scriptOut = File(rtDir, "librt_bridge.script.so")
            scriptOut.writeText(bundled.bundledSource, StandardCharsets.UTF_8)
            return true to "Gadget ready for $packageName (${scripts.size} .js): ${cfgFile.name} + ${scriptOut.name} in ${rtDir.name}/"
        }
        return true to "Gadget config written to ${cfgFile.absolutePath}"
    }

    private fun probeRemotePid(fileName: String, port: Int, suFound: Boolean, suPath: String): Int {
        val portOpen = runCatching {
            Socket().use { s -> s.connect(InetSocketAddress("127.0.0.1", port), 180) }
            true
        }.getOrDefault(false)
        if (!portOpen) return 0
        val (_, out) = PrivilegedShell.execScript(
            script = "pidof $fileName 2>/dev/null\nexit 0\n",
            timeoutSec = 2,
            suFound = suFound,
            suPath = suPath
        )
        return out.split(Regex("\\s+")).firstOrNull()?.toIntOrNull() ?: 1
    }

    private fun readPersistedMap(): Map<String, Any?> =
        if (stateFile.exists()) runCatching { MiniJson.parseObject(stateFile.readText(StandardCharsets.UTF_8)) }.getOrDefault(emptyMap())
        else emptyMap()

    private fun currentFridaArch(): String = when (Build.SUPPORTED_ABIS.firstOrNull().orEmpty()) {
        "arm64-v8a" -> "arm64"
        "x86_64" -> "x86_64"
        "armeabi-v7a" -> "arm"
        else -> "arm64"
    }

    private fun esc(s: String): String = s.replace("\\", "\\\\").replace("\"", "\\\"")
}
