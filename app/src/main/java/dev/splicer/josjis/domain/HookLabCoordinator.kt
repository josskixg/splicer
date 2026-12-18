package dev.splicer.josjis.domain

import android.content.Context
import dev.splicer.josjis.system.LauncherAliasController
import java.io.File
import java.nio.charset.StandardCharsets

/**
 * Coordinates ScriptRepository, ScriptCatalog, WebViewJsSandboxEngine,
 * dual-mode Frida bundle export, and InProcessDexInspector.
 */
class HookLabCoordinator(val appContext: Context) {

    val scriptRepo = ScriptRepository(
        LauncherAliasController.migrateLegacyDir(
            File(appContext.filesDir, "splicer_scripts"),
            File(appContext.filesDir, "ws_scripts")
        )
    )
    val bindingStore = AppScriptBindingStore(File(appContext.filesDir, "app_script_bindings.json"))
    private val exportDir = LauncherAliasController.migrateLegacyDir(
        File(appContext.filesDir, "splicer_exports"),
        File(appContext.filesDir, "ws_out")
    )
    private val scopeDir = LauncherAliasController.migrateLegacyDir(
        File(appContext.filesDir, "splicer_scopes"),
        File(appContext.filesDir, "ws_scopes")
    )
    private val sandboxEngine = WebViewJsSandboxEngine(appContext)

    fun listSavedScripts(): List<SavedScriptItem> = scriptRepo.listScripts()

    fun ensureStarterScriptsSeeded(): List<SavedScriptItem> {
        val current = scriptRepo.listScripts()
        if (current.isNotEmpty()) return current
        StarterDiagnosticScripts.all.forEach { preset ->
            scriptRepo.saveScript(preset.id, "", preset.code)
        }
        return scriptRepo.listScripts()
    }

    fun restoreStarterScripts(): Pair<Int, List<SavedScriptItem>> {
        val existingIds = scriptRepo.listScripts().map { it.id }.toSet()
        var added = 0
        StarterDiagnosticScripts.all.forEach { preset ->
            if (preset.id !in existingIds) {
                scriptRepo.saveScript(preset.id, "", preset.code)
                added++
            }
        }
        return added to scriptRepo.listScripts()
    }

    fun saveScript(name: String, targetPackage: String, code: String): SavedScriptItem =
        scriptRepo.saveScript(name, targetPackage, code)

    fun deleteScript(id: String): Boolean = scriptRepo.deleteScript(id)

    fun renameScript(oldId: String, newName: String): SavedScriptItem? =
        scriptRepo.renameScript(oldId, newName)

    fun createBlankScript(name: String, targetPackage: String): SavedScriptItem =
        scriptRepo.createBlankScript(name, targetPackage)

    fun importBundledCatalog(): Pair<Int, List<SavedScriptItem>> {
        val json = readAsset("runtime/rt_presets.json")
        if (json.isBlank()) return 0 to scriptRepo.listScripts()
        val imported = ScriptCatalog.importAllToRepository(json, scriptRepo)
        return imported.size to scriptRepo.listScripts()
    }

    fun bundleScript(userCode: String): UnifiedScriptCompiler.BundleResult {
        return UnifiedScriptCompiler.bundle(
            userCode = userCode,
            jscoreBootstrap = readAsset("runtime/rt_core.js"),
            fridaCompat = readAsset("runtime/rt_compat.js"),
            jscoreGlobals = readAsset("runtime/rt_env.js"),
            il2cppBridge = readAsset("runtime/rt_meta.js"),
            r2Agent = readAsset("runtime/rt_cli.js")
        )
    }

    fun exportFridaBundle(scriptName: String, userCode: String): Pair<Boolean, String> {
        val bundled = bundleScript(userCode)
        if (!bundled.allowed) return false to bundled.reason
        if (!exportDir.exists()) exportDir.mkdirs()
        val safeName = scriptName.lowercase()
            .replace(Regex("[^a-z0-9_-]+"), "_")
            .trim('_')
            .ifEmpty { "splicer_script" }
        val outFile = File(exportDir, "${safeName}_frida.js")
        outFile.writeText(bundled.bundledSource, StandardCharsets.UTF_8)
        return true to outFile.absolutePath
    }

    suspend fun runInSandbox(userCode: String, hostContextJson: String = "{}"): JsSandboxResult {
        return sandboxEngine.execute(
            userCode = userCode,
            jscoreBootstrap = readAsset("runtime/rt_core.js"),
            fridaCompat = readAsset("runtime/rt_compat.js"),
            jscoreGlobals = readAsset("runtime/rt_env.js"),
            il2cppBridge = readAsset("runtime/rt_meta.js"),
            r2Agent = readAsset("runtime/rt_cli.js"),
            hostContextJson = hostContextJson
        )
    }

    suspend fun runMultiInSandbox(
        scripts: List<SavedScriptItem>,
        hostContextJson: String = "{}"
    ): JsSandboxResult {
        val mergedUserCode = scripts.mapIndexed { idx, item ->
            val safeId = item.id.replace("\"", "")
            buildString {
                appendLine("// === [${idx + 1}/${scripts.size}] $safeId.js ===")
                appendLine("(function(__splicerScriptId) {")
                appendLine(item.code.trim())
                appendLine("})(\"${safeId}\");")
            }
        }.joinToString("\n")
        return runInSandbox(mergedUserCode, hostContextJson)
    }

    fun exportPackageMultiBundle(
        packageName: String,
        scripts: List<SavedScriptItem>
    ): Pair<Boolean, String> {
        val res = UnifiedScriptCompiler.bundleMultiple(
            scripts = scripts,
            jscoreBootstrap = readAsset("runtime/rt_core.js"),
            fridaCompat = readAsset("runtime/rt_compat.js"),
            jscoreGlobals = readAsset("runtime/rt_env.js"),
            il2cppBridge = readAsset("runtime/rt_meta.js"),
            r2Agent = readAsset("runtime/rt_cli.js")
        )
        if (!res.allowed) return false to res.reason
        if (!scopeDir.exists()) scopeDir.mkdirs()
        val safePkg = packageName.lowercase().replace(Regex("[^a-z0-9._-]+"), "_").take(50).ifEmpty { "target" }
        val outFile = File(scopeDir, "${safePkg}_bundle.js")
        outFile.writeText(res.bundledSource, StandardCharsets.UTF_8)
        return true to outFile.absolutePath
    }

    fun searchInProcessMethods(query: String): List<MethodSignatureHit> =
        InProcessDexInspector.searchMethods(query)

    private fun readAsset(path: String): String =
        runCatching { appContext.assets.open(path).bufferedReader().use { it.readText() } }
            .getOrDefault("")
}
