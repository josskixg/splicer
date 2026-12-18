package dev.splicer.josjis.ui

import dev.splicer.josjis.domain.HookLabCoordinator
import dev.splicer.josjis.domain.HookScriptAnalyzer
import dev.splicer.josjis.domain.LogCategory
import dev.splicer.josjis.domain.OverlayFrameState
import dev.splicer.josjis.domain.SavedScriptItem
import dev.splicer.josjis.domain.SplicerDeepLinkParser
import dev.splicer.josjis.domain.SplicerLogHub
import dev.splicer.josjis.nativebridge.NativeCoreGateway
import dev.splicer.josjis.overlay.SplicerOverlayService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Handles Hook Lab, Script Store, JS Sandbox, and DEX Inspector actions for SplicerViewModel.
 */
internal class HookLabActionDelegate(
    private val hookLab: HookLabCoordinator,
    private val gateway: NativeCoreGateway,
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<SplicerUiState>
) {
    fun reloadSavedScripts() {
        scope.launch {
            val (scripts, snap) = withContext(Dispatchers.IO) {
                val list = hookLab.ensureStarterScriptsSeeded()
                list to hookLab.bindingStore.syncWithScripts(list)
            }
            uiState.update { it.copy(savedScripts = scripts, scriptBindings = snap) }
        }
    }

    fun restoreStarterScripts() {
        scope.launch {
            val (added, pair) = withContext(Dispatchers.IO) {
                val (c, list) = hookLab.restoreStarterScripts()
                val snap = hookLab.bindingStore.syncWithScripts(list)
                c to (list to snap)
            }
            uiState.update {
                it.copy(
                    savedScripts = pair.first,
                    scriptBindings = pair.second,
                    bannerMessage = if (added > 0) "Restored $added starter diagnostic script(s)" else "All starter diagnostic scripts already present",
                    bannerIsError = false
                )
            }
        }
    }

    fun updateScriptSource(newCode: String) {
        uiState.update { it.copy(scriptSource = newCode, scriptAudit = HookScriptAnalyzer.analyze(newCode)) }
    }

    fun saveCurrentScript() {
        val st = uiState.value
        val targetPkg = st.scriptTargetPackage.ifBlank { st.selectedTarget?.packageName.orEmpty() }
        scope.launch {
            val (saved, snap) = withContext(Dispatchers.IO) {
                val item = hookLab.saveScript(st.scriptName, targetPkg, st.scriptSource)
                val list = hookLab.listSavedScripts()
                val s = hookLab.bindingStore.syncWithScripts(list)
                (item to list) to s
            }
            uiState.update {
                it.copy(
                    savedScripts = saved.second,
                    scriptBindings = snap,
                    scriptTargetPackage = targetPkg,
                    bannerMessage = "Saved script '${saved.first.id}.js'",
                    bannerIsError = false
                )
            }
        }
    }

    fun loadSavedScript(item: SavedScriptItem) {
        uiState.update {
            it.copy(
                isScriptEditorOpen = true,
                scriptName = item.id,
                scriptTargetPackage = item.targetPackage,
                scriptSource = item.code,
                scriptAudit = HookScriptAnalyzer.analyze(item.code),
                bannerMessage = "Opened '${item.id}.js'",
                bannerIsError = false
            )
        }
    }

    fun deleteSavedScript(id: String) {
        scope.launch {
            val (updated, snap) = withContext(Dispatchers.IO) {
                hookLab.deleteScript(id)
                val list = hookLab.listSavedScripts()
                list to hookLab.bindingStore.onScriptDeleted(id)
            }
            uiState.update { it.copy(savedScripts = updated, scriptBindings = snap, bannerMessage = "Deleted script '$id'", bannerIsError = false) }
        }
    }

    fun bundleCurrentScript() {
        val code = uiState.value.scriptSource
        scope.launch {
            val res = withContext(Dispatchers.IO) { hookLab.bundleScript(code) }
            uiState.update { it.copy(lastBundleSummary = res.reason, bannerMessage = res.reason, bannerIsError = !res.allowed) }
        }
    }

    fun exportFridaBundle() {
        val st = uiState.value
        scope.launch {
            val (ok, info) = withContext(Dispatchers.IO) {
                hookLab.exportFridaBundle(st.scriptName, st.scriptSource)
            }
            uiState.update {
                it.copy(
                    lastExportedBundlePath = if (ok) info else "",
                    bannerMessage = if (ok) "Exported dual-mode Frida bundle -> $info" else info,
                    bannerIsError = !ok
                )
            }
        }
    }

    fun runScriptInSandbox() {
        val st = uiState.value
        val code = st.scriptSource
        val hostCtx = buildHostContextJson(st)
        scope.launch(Dispatchers.IO) {
            val res = hookLab.runInSandbox(code, hostCtx)
            val parsedHud = if (res.ok) {
                val frame = OverlayFrameState.fromJson("""{"frameSeq":${System.currentTimeMillis() % 10000},"primitives":${res.drawPrimitivesJson}}""")
                if (frame.primitives.isNotEmpty()) {
                    SplicerOverlayService.sandboxFrameOverride = frame
                    if (gateway.isAvailable) {
                        withContext(Dispatchers.IO) { gateway.submitOverlaySample("JS Sandbox (${frame.primitives.size} prims)", "#00E5FF") }
                    }
                    frame
                } else null
            } else null

            uiState.update { cur ->
                cur.copy(
                    lastSandboxResult = res,
                    overlayFrame = parsedHud ?: cur.overlayFrame,
                    bannerMessage = if (res.ok) "Sandbox ok (${res.logs.size} log, ${res.busNodesCount} bus)" else res.error,
                    bannerIsError = !res.ok
                )
            }
            if (res.ok) {
                SplicerLogHub.log(LogCategory.SCRIPT, "[${st.scriptName}] Sandbox OK (bus=${res.busNodesCount}, ret=${res.returnValue})")
                SplicerLogHub.logLines(LogCategory.SCRIPT, res.logs)
            } else {
                SplicerLogHub.log(LogCategory.SCRIPT, "[${st.scriptName}] ERR: ${res.error}")
            }
        }
    }

    fun importBundledCatalog() {
        scope.launch {
            val (count, pair) = withContext(Dispatchers.IO) {
                val (c, list) = hookLab.importBundledCatalog()
                val snap = hookLab.bindingStore.syncWithScripts(list)
                c to (list to snap)
            }
            uiState.update {
                it.copy(savedScripts = pair.first, scriptBindings = pair.second, bannerMessage = "Imported $count curated script(s) to Script Store", bannerIsError = false)
            }
        }
    }

    fun runDexSearch() {
        val q = uiState.value.dexQuery
        scope.launch {
            val hits = withContext(Dispatchers.IO) { hookLab.searchInProcessMethods(q) }
            uiState.update { it.copy(dexHits = hits) }
        }
    }

    fun insertDexSnippet(snippet: String) {
        val merged = uiState.value.scriptSource.trimEnd() + "\n" + snippet
        uiState.update {
            it.copy(
                scriptSource = merged,
                scriptAudit = HookScriptAnalyzer.analyze(merged),
                bannerMessage = "Inserted Splicer.bus snippet",
                bannerIsError = false
            )
        }
    }

    fun handleDeepLink(rawUri: String) {
        val parsed = SplicerDeepLinkParser.parse(rawUri) ?: return
        if (parsed.host == "script" && parsed.code.isNotBlank()) {
            uiState.update {
                it.copy(
                    activeMainTab = 2,
                    isScriptEditorOpen = true,
                    scriptName = parsed.name.ifBlank { "imported_link" },
                    scriptTargetPackage = parsed.targetPackage,
                    scriptSource = parsed.code,
                    scriptAudit = HookScriptAnalyzer.analyze(parsed.code),
                    bannerMessage = "Imported script from splicer:// deep-link",
                    bannerIsError = false
                )
            }
        }
    }

    private fun buildHostContextJson(st: SplicerUiState): String {
        val pkg = (st.selectedTarget?.packageName ?: "dev.splicer.josjis").replace("\"", "")
        val abi = st.status.abi.replace("\"", "")
        return """{"packageName":"$pkg","pid":${st.status.pid},"uid":${st.status.uid},"abi":"$abi","pageSize":${st.status.pageSize},"suFound":${st.status.suFound},"kernelNodeFound":${st.status.kernelNodeFound}}"""
    }
}
