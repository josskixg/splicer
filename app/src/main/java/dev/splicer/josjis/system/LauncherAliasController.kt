package dev.splicer.josjis.system

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * Switches between the default launcher entry and a neutral `SysNotes` launcher alias
 * using standard Android `PackageManager.setComponentEnabledSetting`.
 */
object LauncherAliasController {
    private const val DEFAULT_ALIAS = "dev.splicer.josjis.MainActivityAlias"
    private const val NEUTRAL_ALIAS = "dev.splicer.josjis.NeutralNotesAlias"

    fun isNeutralEnabled(context: Context): Boolean = runCatching {
        val state = context.packageManager.getComponentEnabledSetting(ComponentName(context, NEUTRAL_ALIAS))
        state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
    }.getOrDefault(false)

    fun setNeutralEnabled(context: Context, neutral: Boolean): Boolean = runCatching {
        val pm = context.packageManager
        val defComp = ComponentName(context, DEFAULT_ALIAS)
        val neuComp = ComponentName(context, NEUTRAL_ALIAS)
        val flags = PackageManager.DONT_KILL_APP
        if (neutral) {
            pm.setComponentEnabledSetting(neuComp, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, flags)
            pm.setComponentEnabledSetting(defComp, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, flags)
        } else {
            pm.setComponentEnabledSetting(defComp, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, flags)
            pm.setComponentEnabledSetting(neuComp, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, flags)
        }
        true
    }.getOrDefault(false)

    fun migrateLegacyDir(legacy: java.io.File, target: java.io.File): java.io.File {
        if (!target.exists() && legacy.exists() && legacy.isDirectory) {
            if (!legacy.renameTo(target)) {
                target.mkdirs()
                legacy.listFiles()?.forEach { f ->
                    runCatching { f.copyTo(java.io.File(target, f.name), overwrite = false) }
                }
            }
        }
        if (!target.exists()) target.mkdirs()
        return target
    }

    fun wipeTempFiles(context: Context): Int {
        var count = 0
        val dirs = listOf(
            context.cacheDir,
            java.io.File(context.filesDir, "ws_rt"),
            java.io.File(context.filesDir, "splicer_rt")
        )
        dirs.forEach { dir ->
            dir.listFiles()?.forEach { f ->
                val isTemp = f.name.endsWith(".tmp") || f.name.endsWith(".part") || f.name.endsWith(".log")
                if (f.isFile && (isTemp || dir == context.cacheDir) && f.delete()) count++
            }
        }
        return count
    }
}
