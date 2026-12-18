package dev.splicer.josjis.system

import android.os.ParcelFileDescriptor
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.TimeUnit
import moe.shizuku.server.IRemoteProcess

internal interface PrivilegedProcessHandle {
    fun destroy()
}

/**
 * Unified privileged command & file-staging executor over Direct Root `su` (with explicit
 * `/debug_ramdisk/su` resolution) or Shizuku / Shizuku-Next `IRemoteProcess`.
 */
internal object PrivilegedShell {

    private val suCandidates = listOf(
        "/debug_ramdisk/su",
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "/vendor/bin/su"
    )

    fun resolveSuBinary(hintPath: String = ""): String {
        if (hintPath.isNotBlank() && File(hintPath).canExecute()) return hintPath
        for (path in suCandidates) {
            if (File(path).canExecute()) return path
        }
        return "su"
    }

    fun execScript(
        script: String,
        timeoutSec: Long = 4,
        suFound: Boolean = false,
        suPath: String = ""
    ): Pair<Int, String> {
        if (suFound) {
            execViaSu(resolveSuBinary(suPath), script, timeoutSec)?.let { return it }
        }
        execViaShizuku(script, timeoutSec)?.let { return it }
        return -1 to "No root `su` or active Shizuku session"
    }

    fun stageFileToTmp(
        localFile: File,
        remotePath: String,
        modeOctal: String,
        selinuxType: String,
        suFound: Boolean = false,
        suPath: String = ""
    ): Pair<Boolean, String> {
        if (!localFile.exists()) return false to "Missing local file ${localFile.name}"
        val stageCmd = buildString {
            append("rm -f \"").append(remotePath).append(".tmp\" && ")
            append("cat > \"").append(remotePath).append(".tmp\" && ")
            append("mv -f \"").append(remotePath).append(".tmp\" \"").append(remotePath).append("\" && ")
            append("(chown 0:2000 \"").append(remotePath).append("\" 2>/dev/null || true) && ")
            append("chmod ").append(modeOctal).append(" \"").append(remotePath).append("\" && ")
            append("(chcon u:object_r:").append(selinuxType).append(":s0 \"").append(remotePath)
            append("\" 2>/dev/null || restorecon \"").append(remotePath).append("\" 2>/dev/null || true)")
        }
        if (suFound) {
            streamToCommand(resolveSuBinary(suPath), stageCmd, localFile)?.let { return it }
        }
        streamToShizuku(stageCmd, localFile)?.let { return it }
        return false to "No root `su` or Shizuku session available to stage ${localFile.name}"
    }

    fun startStreamingScript(
        script: String,
        suFound: Boolean = false,
        suPath: String = "",
        onLogLine: (String) -> Unit,
        onExit: (Int) -> Unit
    ): Result<PrivilegedProcessHandle> {
        if (suFound) {
            val res = startSuStream(resolveSuBinary(suPath), script, onLogLine, onExit)
            if (res.isSuccess) return res
        }
        return startShizukuStream(script, onLogLine, onExit)
    }

    private fun execViaSu(suBin: String, script: String, timeoutSec: Long): Pair<Int, String>? =
        runCatching {
            val p = ProcessBuilder(suBin, "-c", "sh").redirectErrorStream(true).start()
            p.outputStream.bufferedWriter().use {
                it.write(script)
                if (!script.endsWith("\n")) it.write("\n")
                it.write("exit\n")
            }
            val sb = StringBuilder()
            val reader = Thread({
                runCatching {
                    p.inputStream.bufferedReader().use { r ->
                        val buf = CharArray(2048)
                        var n: Int
                        while (r.read(buf).also { n = it } != -1 && sb.length < 16384) {
                            sb.append(buf, 0, n)
                        }
                    }
                }
            }, "splicer-su-read").apply { isDaemon = true; start() }
            val done = p.waitFor(timeoutSec, TimeUnit.SECONDS)
            if (!done) {
                runCatching { p.destroy() }
                runCatching { p.inputStream.close() }
            }
            reader.join(400L)
            val code = if (done) p.exitValue() else -2
            code to sb.toString().trim()
        }.getOrNull()

    private fun execViaShizuku(script: String, timeoutSec: Long): Pair<Int, String>? {
        val rp = ShizukuShellClient.openRemoteProcess(arrayOf("sh")) ?: return null
        return runCatching {
            ParcelFileDescriptor.AutoCloseOutputStream(rp.outputStream).use { out ->
                out.write(script.toByteArray())
                if (!script.endsWith("\n")) out.write('\n'.code)
                out.write("exit\n".toByteArray())
                out.flush()
            }
            val outBuf = StringBuilder()
            val errBuf = StringBuilder()
            val tOut = spawnBoundedDrain(rp.inputStream, outBuf)
            val tErr = spawnBoundedDrain(rp.errorStream, errBuf)
            val finished = rp.waitForTimeout(timeoutSec * 1000L, "MILLISECONDS")
            if (!finished) runCatching { rp.destroy() }
            tOut.join(400L)
            tErr.join(400L)
            val code = if (finished) runCatching { rp.exitValue() }.getOrDefault(0) else -2
            val merged = listOf(outBuf.toString(), errBuf.toString())
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .joinToString("\n")
            code to merged
        }.getOrNull()
    }

    private fun spawnBoundedDrain(pfd: ParcelFileDescriptor?, dst: StringBuilder): Thread =
        Thread({
            if (pfd != null) {
                runCatching {
                    ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().use { r ->
                        val buf = CharArray(2048)
                        var n: Int
                        while (r.read(buf).also { n = it } != -1 && dst.length < 16384) {
                            dst.append(buf, 0, n)
                        }
                    }
                }
            }
        }, "splicer-shizuku-read").apply { isDaemon = true; start() }

    private fun streamToCommand(suBin: String, cmd: String, file: File): Pair<Boolean, String>? =
        runCatching {
            val p = ProcessBuilder(suBin, "-c", cmd).redirectErrorStream(true).start()
            copyFileAndClose(file, p.outputStream)
            val out = p.inputStream.bufferedReader().readText().trim()
            val ok = p.waitFor(8, TimeUnit.SECONDS) && p.exitValue() == 0
            ok to if (ok) "Staged ${file.name}" else out.ifBlank { "Stage failed (su)" }
        }.getOrNull()

    private fun streamToShizuku(cmd: String, file: File): Pair<Boolean, String>? {
        val rp = ShizukuShellClient.openRemoteProcess(arrayOf("sh", "-c", cmd)) ?: return null
        return runCatching {
            ParcelFileDescriptor.AutoCloseOutputStream(rp.outputStream).use { out ->
                file.inputStream().use { inp -> inp.copyTo(out, 16384) }
                out.flush()
            }
            val err = readFdAll(rp.errorStream).ifBlank { readFdAll(rp.inputStream) }.trim()
            val ok = rp.waitForTimeout(8000L, "MILLISECONDS") && rp.exitValue() == 0
            if (!ok) runCatching { rp.destroy() }
            ok to if (ok) "Staged ${file.name} via Shizuku" else err.ifBlank { "Shizuku stage failed" }
        }.getOrNull()
    }

    private fun startSuStream(
        suBin: String,
        script: String,
        onLogLine: (String) -> Unit,
        onExit: (Int) -> Unit
    ): Result<PrivilegedProcessHandle> = runCatching {
        val proc = ProcessBuilder(suBin, "-c", "sh").redirectErrorStream(true).start()
        proc.outputStream.bufferedWriter().use {
            it.write(script)
            if (!script.endsWith("\n")) it.write("\n")
        }
        val handle = object : PrivilegedProcessHandle {
            override fun destroy() {
                runCatching { proc.destroy() }
            }
        }
        spawnReaderThread(proc.inputStream, { runCatching { proc.waitFor() }.getOrDefault(-1) }, onLogLine, onExit)
        handle
    }

    private fun startShizukuStream(
        script: String,
        onLogLine: (String) -> Unit,
        onExit: (Int) -> Unit
    ): Result<PrivilegedProcessHandle> {
        val rp = ShizukuShellClient.openRemoteProcess(arrayOf("sh"))
            ?: return Result.failure(IllegalStateException("Root `su` unavailable and Shizuku not authorized"))
        return runCatching {
            ParcelFileDescriptor.AutoCloseOutputStream(rp.outputStream).use { out ->
                out.write(script.toByteArray())
                if (!script.endsWith("\n")) out.write('\n'.code)
                out.flush()
            }
            val stdout = ParcelFileDescriptor.AutoCloseInputStream(rp.inputStream)
            val stderr = ParcelFileDescriptor.AutoCloseInputStream(rp.errorStream)
            val handle = object : PrivilegedProcessHandle {
                override fun destroy() {
                    runCatching { rp.destroy() }
                }
            }
            spawnReaderThread(stderr, null, onLogLine, null)
            spawnReaderThread(stdout, { runCatching { rp.waitFor() }.getOrDefault(-1) }, onLogLine, onExit)
            handle
        }
    }

    private fun spawnReaderThread(
        stream: InputStream,
        waitExit: (() -> Int)?,
        onLogLine: (String) -> Unit,
        onExit: ((Int) -> Unit)?
    ) {
        Thread({
            runCatching {
                stream.bufferedReader().forEachLine { line ->
                    if (line.isNotBlank()) onLogLine(line)
                }
            }
            if (onExit != null && waitExit != null) {
                onExit(waitExit())
            }
        }, "splicer-priv-io").apply { isDaemon = true }.start()
    }

    private fun copyFileAndClose(file: File, out: OutputStream) {
        out.use { dst ->
            file.inputStream().use { src -> src.copyTo(dst, 16384) }
            dst.flush()
        }
    }

    private fun readFdAll(pfd: ParcelFileDescriptor?): String {
        if (pfd == null) return ""
        return runCatching {
            ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().use { it.readText() }
        }.getOrDefault("")
    }
}
