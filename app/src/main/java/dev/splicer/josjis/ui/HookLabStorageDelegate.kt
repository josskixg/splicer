package dev.splicer.josjis.ui

import dev.splicer.josjis.domain.ApkForensicsReport
import dev.splicer.josjis.domain.EngineHookTemplateGenerator
import dev.splicer.josjis.domain.HookLabCoordinator
import dev.splicer.josjis.domain.HookScriptAnalyzer
import dev.splicer.josjis.domain.InstalledTargetApp
import dev.splicer.josjis.domain.LogCategory
import dev.splicer.josjis.domain.SavedScriptItem
import dev.splicer.josjis.domain.ScriptStorageIo
import dev.splicer.josjis.domain.SplicerLogHub
import dev.splicer.josjis.system.RemoteUrlResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Handles SAF `.js` file/folder import, storage export, blank script creation, renaming,
 * and target-linked script scaffolding for SplicerViewModel.
 */
internal class HookLabStorageDelegate(
    private val hookLab: HookLabCoordinator,
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<SplicerUiState>
) {
    fun importFromUris(rawUris: List<String>) {
        if (rawUris.isEmpty()) return
        scope.launch {
            val (summary, allScripts) = withContext(Dispatchers.IO) {
                val s = ScriptStorageIo.importScriptsFromUris(
                    context = hookLab.appContext,
                    rawUris = rawUris,
                    repo = hookLab.scriptRepo,
                    defaultTarget = ""
                )
                s to hookLab.listSavedScripts()
            }
            applyImportSummary(summary.imported, summary.skipped, allScripts)
        }
    }

    fun importFromFolderUri(rawTreeUri: String) {
        if (rawTreeUri.isBlank()) return
        scope.launch {
            val (summary, allScripts) = withContext(Dispatchers.IO) {
                val s = ScriptStorageIo.importScriptsFromFolderTree(hookLab.appContext, rawTreeUri, hookLab.scriptRepo)
                s to hookLab.listSavedScripts()
            }
            applyImportSummary(summary.imported, summary.skipped, allScripts)
        }
    }

    fun importFromUrl(rawUrl: String, customName: String = "") {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            uiState.update { it.copy(bannerMessage = "Paste a .js script URL first", bannerIsError = true) }
            return
        }
        uiState.update { it.copy(bannerMessage = "Downloading .js from URL...", bannerIsError = false) }
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                RemoteUrlResolver.fetchScriptFromUrl(trimmed, customName, defaultTarget = "")
            }
            res.fold(
                onSuccess = { payload ->
                    val (saved, all, snap) = withContext(Dispatchers.IO) {
                        val item = hookLab.saveScript(payload.suggestedName, payload.targetPackage, payload.code)
                        val list = hookLab.listSavedScripts()
                        val s = hookLab.bindingStore.syncWithScripts(list)
                        Triple(item, list, s)
                    }
                    SplicerLogHub.log(LogCategory.SCRIPT, "Imported '${saved.id}.js' (${payload.byteSize} B) from URL")
                    uiState.update {
                        it.copy(
                            activeMainTab = 2,
                            isScriptEditorOpen = true,
                            savedScripts = all,
                            scriptBindings = snap,
                            scriptName = saved.id,
                            scriptTargetPackage = saved.targetPackage,
                            scriptSource = saved.code,
                            scriptAudit = HookScriptAnalyzer.analyze(saved.code),
                            bannerMessage = "Imported '${saved.id}.js' from URL",
                            bannerIsError = false
                        )
                    }
                },
                onFailure = { err ->
                    uiState.update { it.copy(bannerMessage = err.message ?: "URL download failed", bannerIsError = true) }
                }
            )
        }
    }

    fun handleSharedText(rawText: String, suggestedName: String = "shared_script") {
        val cleaned = rawText.trim()
        if (cleaned.isEmpty()) return
        uiState.update {
            it.copy(
                activeMainTab = 2,
                isScriptEditorOpen = true,
                scriptName = suggestedName,
                scriptSource = cleaned,
                scriptAudit = HookScriptAnalyzer.analyze(cleaned),
                bannerMessage = "Loaded shared script into IDE",
                bannerIsError = false
            )
        }
    }

    private fun applyImportSummary(
        imported: List<SavedScriptItem>,
        skipped: List<String>,
        allScripts: List<SavedScriptItem>
    ) {
        val first = imported.firstOrNull()
        val msg = when {
            imported.isNotEmpty() && skipped.isEmpty() -> "Imported ${imported.size} script(s) from storage"
            imported.isNotEmpty() -> "Imported ${imported.size}, skipped ${skipped.size}: ${skipped.first()}"
            skipped.isNotEmpty() -> skipped.first()
            else -> "No scripts imported"
        }
        SplicerLogHub.log(LogCategory.SCRIPT, msg)
        val snap = hookLab.bindingStore.syncWithScripts(allScripts)
        uiState.update { cur ->
            cur.copy(
                activeMainTab = if (first != null) 2 else cur.activeMainTab,
                isScriptEditorOpen = if (imported.size == 1) true else cur.isScriptEditorOpen,
                savedScripts = allScripts,
                scriptBindings = snap,
                scriptName = first?.id ?: cur.scriptName,
                scriptTargetPackage = first?.targetPackage ?: cur.scriptTargetPackage,
                scriptSource = first?.code ?: cur.scriptSource,
                scriptAudit = if (first != null) HookScriptAnalyzer.analyze(first.code) else cur.scriptAudit,
                bannerMessage = msg,
                bannerIsError = imported.isEmpty()
            )
        }
    }

    fun createBlankScript(name: String, targetPackage: String) {
        scope.launch {
            val (created, list, snap) = withContext(Dispatchers.IO) {
                val item = hookLab.createBlankScript(name, targetPackage)
                val all = hookLab.listSavedScripts()
                val s = hookLab.bindingStore.syncWithScripts(all)
                Triple(item, all, s)
            }
            uiState.update {
                it.copy(
                    isScriptEditorOpen = true,
                    savedScripts = list,
                    scriptBindings = snap,
                    scriptName = created.id,
                    scriptTargetPackage = created.targetPackage,
                    scriptSource = created.code,
                    scriptAudit = HookScriptAnalyzer.analyze(created.code),
                    bannerMessage = "Created '${created.id}.js'",
                    bannerIsError = false
                )
            }
        }
    }

    fun renameSavedScript(oldId: String, newName: String) {
        scope.launch {
            val (renamed, list, snap) = withContext(Dispatchers.IO) {
                val r = hookLab.renameScript(oldId, newName)
                val all = hookLab.listSavedScripts()
                val s = if (r != null) hookLab.bindingStore.onScriptRenamed(oldId, r.id) else hookLab.bindingStore.loadSnapshot()
                Triple(r, all, s)
            }
            uiState.update { cur ->
                cur.copy(
                    savedScripts = list,
                    scriptBindings = snap,
                    scriptName = if (cur.scriptName == oldId && renamed != null) renamed.id else cur.scriptName,
                    bannerMessage = if (renamed != null) "Renamed to '${renamed.id}.js'" else "Rename failed",
                    bannerIsError = renamed == null
                )
            }
        }
    }

    fun prepareExportToStorage(scriptId: String?, asFridaBundle: Boolean) {
        val st = uiState.value
        val item = if (scriptId != null) st.savedScripts.firstOrNull { it.id == scriptId } else null
        val baseName = (item?.id ?: st.scriptName).ifBlank { "splicer_script" }
        val targetPkg = item?.targetPackage ?: st.scriptTargetPackage
        val rawCode = item?.code ?: st.scriptSource

        if (asFridaBundle) {
            scope.launch {
                val res = withContext(Dispatchers.IO) { hookLab.bundleScript(rawCode) }
                if (!res.allowed) {
                    uiState.update { it.copy(bannerMessage = res.reason, bannerIsError = true) }
                } else {
                    uiState.update {
                        it.copy(
                            pendingExportContent = res.bundledSource,
                            pendingExportFileName = "${baseName}_frida.js"
                        )
                    }
                }
            }
        } else {
            val content = if (targetPkg.isNotBlank()) "// @target $targetPkg\n$rawCode" else rawCode
            uiState.update {
                it.copy(pendingExportContent = content, pendingExportFileName = "$baseName.js")
            }
        }
    }

    fun completeExportToUri(rawTargetUri: String) {
        val content = uiState.value.pendingExportContent
        val fileName = uiState.value.pendingExportFileName
        if (content.isEmpty()) return
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                ScriptStorageIo.exportTextToUri(hookLab.appContext, rawTargetUri, content)
            }
            res.fold(
                onSuccess = { bytes ->
                    uiState.update {
                        it.copy(
                            pendingExportContent = "",
                            pendingExportFileName = "",
                            bannerMessage = "Saved $fileName ($bytes B) to device storage",
                            bannerIsError = false
                        )
                    }
                },
                onFailure = { err ->
                    uiState.update {
                        it.copy(
                            pendingExportContent = "",
                            pendingExportFileName = "",
                            bannerMessage = "Export failed: ${err.message ?: "error"}",
                            bannerIsError = true
                        )
                    }
                }
            )
        }
    }

    fun cancelPendingExport() {
        uiState.update { it.copy(pendingExportContent = "", pendingExportFileName = "") }
    }

    fun createScriptForTarget(app: InstalledTargetApp) {
        val safePkg = app.packageName.substringAfterLast('.').ifBlank { "target" }
        val name = "hook_$safePkg"
        val code = buildString {
            appendLine("// Target: ${app.label} (${app.packageName})")
            appendLine("console.log(\"[splicer] hooking ${app.packageName}\");")
            appendLine("if (typeof Java !== \"undefined\" && Java.available) {")
            appendLine("    Java.perform(function () {")
            appendLine("        console.log(\"[Java] VM attached inside ${app.packageName}\");")
            appendLine("    });")
            appendLine("}")
        }.trimEnd()
        uiState.update {
            it.copy(
                activeMainTab = 2,
                isScriptEditorOpen = true,
                selectedTarget = app,
                targetForensics = null,
                scriptName = name,
                scriptTargetPackage = app.packageName,
                scriptSource = code,
                scriptAudit = HookScriptAnalyzer.analyze(code),
                bannerMessage = "Prepared script template for ${app.packageName}",
                bannerIsError = false
            )
        }
    }

    fun createEngineScriptForTarget(report: ApkForensicsReport) {
        val (name, code) = EngineHookTemplateGenerator.generateForReport(report)
        scope.launch {
            val (saved, all, snap) = withContext(Dispatchers.IO) {
                val item = hookLab.saveScript(name, report.packageName, code)
                val currentSnap = hookLab.bindingStore.loadSnapshot()
                val updatedSnap = if (item.id !in currentSnap.directScriptsForPackage(report.packageName)) {
                    hookLab.bindingStore.togglePackageScript(report.packageName, item.id)
                } else currentSnap
                Triple(item, hookLab.listSavedScripts(), updatedSnap)
            }
            SplicerLogHub.log(LogCategory.SCRIPT, "Generated ${report.detectedEngine} template '${saved.id}.js' for ${report.packageName}")
            uiState.update {
                it.copy(
                    activeMainTab = 2,
                    isScriptEditorOpen = true,
                    targetForensics = null,
                    savedScripts = all,
                    scriptBindings = snap,
                    scriptName = saved.id,
                    scriptTargetPackage = report.packageName,
                    scriptSource = saved.code,
                    scriptAudit = HookScriptAnalyzer.analyze(saved.code),
                    bannerMessage = "Created ${report.detectedEngine} template '${saved.id}.js'",
                    bannerIsError = false
                )
            }
        }
    }
}
