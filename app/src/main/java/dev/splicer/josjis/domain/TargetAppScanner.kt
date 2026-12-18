package dev.splicer.josjis.domain

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build

/**
 * Isolates Android PackageManager enumeration and runtime JS asset reading from SplicerViewModel.
 */
object TargetAppScanner {
    fun listInstalledTargets(context: Context): List<InstalledTargetApp> {
        val pm = context.packageManager
        val apps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledApplications(0)
        }
        return apps.map { info ->
            val sys = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            val debuggable = (info.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
            val label = runCatching { pm.getApplicationLabel(info).toString() }
                .getOrDefault(info.packageName)
            InstalledTargetApp(
                packageName = info.packageName,
                label = label,
                uid = info.uid,
                nativeLibDir = info.nativeLibraryDir ?: "none",
                isSystemApp = sys,
                targetSdk = info.targetSdkVersion,
                isDebuggable = debuggable
            )
        }.sortedWith(compareBy({ it.isSystemApp }, { it.label.lowercase() }))
    }

    fun bundleWithRuntimeAssets(context: Context, userCode: String): UnifiedScriptCompiler.BundleResult {
        val readAsset = { path: String ->
            runCatching { context.assets.open(path).bufferedReader().use { it.readText() } }
                .getOrDefault("")
        }
        return UnifiedScriptCompiler.bundle(
            userCode = userCode,
            jscoreBootstrap = readAsset("runtime/rt_core.js"),
            fridaCompat = readAsset("runtime/rt_compat.js"),
            jscoreGlobals = readAsset("runtime/rt_env.js"),
            il2cppBridge = readAsset("runtime/rt_meta.js"),
            r2Agent = readAsset("runtime/rt_cli.js")
        )
    }
}
