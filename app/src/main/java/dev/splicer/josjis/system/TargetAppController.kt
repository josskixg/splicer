package dev.splicer.josjis.system

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import dev.splicer.josjis.domain.EngineStatus
import java.io.File
import java.nio.charset.StandardCharsets

/**
 * Manages persisted armed target scopes, device summary telemetry,
 * and JsHook-style target app actions (launch, App Info settings, privileged force-stop).
 */
object TargetAppController {

    private const val ARMED_FILE = "armed_targets.txt"
    private val pkgRegex = Regex("^[a-zA-Z0-9._]+$")

    fun loadArmedPackages(context: Context): Set<String> {
        val file = File(context.filesDir, ARMED_FILE)
        if (!file.exists()) return emptySet()
        return runCatching {
            file.readLines(StandardCharsets.UTF_8)
                .map { it.trim() }
                .filter { it.isNotEmpty() && pkgRegex.matches(it) }
                .toSet()
        }.getOrDefault(emptySet())
    }

    fun toggleArmedPackage(context: Context, packageName: String): Pair<Boolean, Set<String>> {
        if (!pkgRegex.matches(packageName)) return false to loadArmedPackages(context)
        val current = loadArmedPackages(context).toMutableSet()
        val nowArmed = if (current.contains(packageName)) {
            current.remove(packageName)
            false
        } else {
            current.add(packageName)
            true
        }
        val file = File(context.filesDir, ARMED_FILE)
        runCatching {
            file.writeText(current.sorted().joinToString("\n"), StandardCharsets.UTF_8)
        }
        return nowArmed to current
    }

    fun readDeviceSummary(status: EngineStatus): List<Pair<String, String>> = listOf(
        "Manufacturer" to Build.MANUFACTURER,
        "Model" to "${Build.MODEL} (${Build.DEVICE})",
        "Android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        "Kernel" to (System.getProperty("os.version") ?: "unknown"),
        "ABI / Page" to "${status.abi} · ${status.pageSize} B",
        "UID / PID" to "uid=${status.uid} · pid=${status.pid}"
    )

    fun launchPackage(context: Context, packageName: String): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) ?: return false
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun openPackageSettings(context: Context, packageName: String): Boolean {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:$packageName")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun forceStopPrivileged(
        packageName: String,
        suFound: Boolean = false,
        suPath: String = ""
    ): Pair<Boolean, String> {
        if (!pkgRegex.matches(packageName)) {
            return false to "Invalid package name rejected"
        }
        val (code, out) = PrivilegedShell.execScript(
            script = "am force-stop $packageName",
            timeoutSec = 3,
            suFound = suFound,
            suPath = suPath
        )
        return if (code == 0) {
            val via = if (suFound) "root" else "Shizuku"
            true to "Force-stopped $packageName via $via"
        } else {
            false to "am force-stop failed (exit=$code): ${out.ifBlank { "check root or Shizuku" }}"
        }
    }
}
