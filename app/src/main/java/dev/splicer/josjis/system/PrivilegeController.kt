package dev.splicer.josjis.system

import android.content.Context
import android.content.Intent
import android.os.Build
import java.io.File
import java.util.concurrent.TimeUnit

enum class PrivilegeTier(val title: String) {
    ROOT_SU("Root APK (UID 0)"),
    SHIZUKU_ROOT("Shizuku Root (UID 0)"),
    SHIZUKU_SHELL("Shizuku / ADB (UID 2000)"),
    APP_SANDBOX("App Sandbox (Non-Root)")
}

data class PrivilegeStatus(
    val activeTier: PrivilegeTier = PrivilegeTier.APP_SANDBOX,
    val suAvailable: Boolean = false,
    val suPath: String = "",
    val shizukuInstalled: Boolean = false,
    val shizukuVersion: String = "",
    val shizukuBinderAlive: Boolean = false,
    val shizukuPermissionGranted: Boolean = false,
    val shizukuManagerPackage: String = "",
    val shizukuServerUid: Int = -1,
    val appNativeLibDir: String = ""
) {
    val canExecRoot: Boolean
        get() = suAvailable || (shizukuBinderAlive && shizukuPermissionGranted && shizukuServerUid == 0)

    val canExecShell: Boolean
        get() = suAvailable || (shizukuBinderAlive && shizukuPermissionGranted)

    val execLabel: String
        get() = when {
            suAvailable -> "su"
            canExecRoot -> "Shizuku Root"
            canExecShell -> "Shizuku"
            else -> "ADB"
        }
}

/**
 * 4-Tier standalone APK privilege resolver:
 * `Root su` -> `Shizuku Root (UID 0)` -> `Shizuku Shell (UID 2000)` -> `App Sandbox`.
 */
object PrivilegeController {

    fun resolveActiveTier(
        suAvailable: Boolean,
        shizukuInstalled: Boolean,
        shizukuBinderAlive: Boolean,
        shizukuPermissionGranted: Boolean,
        shizukuServerUid: Int = -1
    ): PrivilegeTier = when {
        suAvailable -> PrivilegeTier.ROOT_SU
        shizukuBinderAlive && shizukuPermissionGranted && shizukuServerUid == 0 -> PrivilegeTier.SHIZUKU_ROOT
        (shizukuInstalled || shizukuBinderAlive) && (shizukuPermissionGranted || shizukuBinderAlive) ->
            PrivilegeTier.SHIZUKU_SHELL
        else -> PrivilegeTier.APP_SANDBOX
    }

    fun buildDaemonCommand(
        appNativeLibDir: String,
        appUid: Int,
        watchPackage: String,
        tier: PrivilegeTier,
        targetDebuggable: Boolean
    ): String {
        val binDir = appNativeLibDir.ifBlank { "/data/app/<splicer>/lib/arm64" }
        val watchArg = if (watchPackage.isNotBlank()) " --watch $watchPackage" else ""
        val binCmd = "\"$binDir/libsplicerd.so\"$watchArg --allow-uid $appUid"
        return when (tier) {
            PrivilegeTier.ROOT_SU, PrivilegeTier.SHIZUKU_ROOT -> "su -c '$binCmd &'"
            PrivilegeTier.SHIZUKU_SHELL, PrivilegeTier.APP_SANDBOX -> {
                val note = if (targetDebuggable) {
                    "# Debuggable target: accessible via non-root UID 2000 (run-as $watchPackage / Frida Gadget)"
                } else {
                    "# Release target: UID 2000 can observe process spawn; internal memory/hooks require Root"
                }
                "rish -c '$binCmd &'  # or via adb shell\n$note"
            }
        }
    }

    fun probe(context: Context, engineSuFound: Boolean, engineSuPath: String): PrivilegeStatus {
        val mgr = ShizukuShellClient.discoverManager(context)
        if (mgr.installed && !ShizukuShellClient.rawBinderAlive()) {
            ShizukuShellClient.requestBinderFromManager(context)
        } else if (ShizukuShellClient.rawBinderAlive()) {
            ShizukuShellClient.refreshSelfPermission()
        }
        val shizukuState = ShizukuShellClient.state.value
        val binderAlive = shizukuState.binderAlive
        val permGranted = shizukuState.permissionGranted
        val serverUid = shizukuState.serverUid
        val libDir = context.applicationInfo.nativeLibraryDir.orEmpty()

        return PrivilegeStatus(
            activeTier = resolveActiveTier(engineSuFound, mgr.installed, binderAlive, permGranted, serverUid),
            suAvailable = engineSuFound,
            suPath = engineSuPath,
            shizukuInstalled = mgr.installed,
            shizukuVersion = mgr.versionName,
            shizukuBinderAlive = binderAlive,
            shizukuPermissionGranted = permGranted,
            shizukuManagerPackage = mgr.packageName,
            shizukuServerUid = serverUid,
            appNativeLibDir = libDir
        )
    }

    fun startDaemonViaRootSu(
        context: Context,
        watchPackage: String,
        appUid: Int,
        suPath: String = ""
    ): Pair<Boolean, String> {
        val libDir = context.applicationInfo.nativeLibraryDir.orEmpty()
        val bin = File(libDir, "libsplicerd.so")
        if (!bin.exists()) {
            return false to "libsplicerd.so not found in $libDir (build APK with jniLibs)"
        }
        val watchArg = if (watchPackage.isNotBlank()) " --watch $watchPackage" else ""
        val shellCmd = "\"${bin.absolutePath}\" --allow-uid $appUid$watchArg >/dev/null 2>&1 &"
        val suBin = PrivilegedShell.resolveSuBinary(suPath)
        return runCatching {
            val proc = ProcessBuilder(suBin, "-c", shellCmd)
                .redirectErrorStream(true)
                .start()
            val exited = proc.waitFor(2, TimeUnit.SECONDS)
            Thread.sleep(350L)
            if (exited && proc.exitValue() != 0) {
                false to "su denied or failed (exit=${proc.exitValue()})"
            } else {
                true to "Launched libsplicerd.so via $suBin"
            }
        }.getOrElse { err ->
            false to "su launch failed: ${err.message ?: "unknown error"}"
        }
    }

    fun openShizukuManager(context: Context): Boolean {
        val pkg = ShizukuShellClient.discoverManager(context).packageName
            .ifBlank { SplicerShizukuProvider.SHIZUKU_PACKAGE }
        val launch = context.packageManager
            .getLaunchIntentForPackage(pkg)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) ?: return false
        return runCatching {
            context.startActivity(launch)
            true
        }.getOrDefault(false)
    }
}
