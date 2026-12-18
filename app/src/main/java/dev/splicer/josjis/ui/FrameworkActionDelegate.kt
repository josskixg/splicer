package dev.splicer.josjis.ui

import android.app.Application
import dev.splicer.josjis.domain.FrameworkItemState
import dev.splicer.josjis.domain.FrameworkKind
import dev.splicer.josjis.domain.HookLabCoordinator
import dev.splicer.josjis.domain.LogCategory
import dev.splicer.josjis.domain.SplicerLogHub
import dev.splicer.josjis.nativebridge.NativeCoreGateway
import dev.splicer.josjis.system.RuntimeFrameworkManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Handles Framework Manager lifecycle (`FridaMod` / `FridaServer` / `FridaInject` / `FridaGadget`)
 * including GitHub release downloads, direct URL installs, SAF imports, and server controls.
 */
internal class FrameworkActionDelegate(
    private val app: Application,
    private val hookLab: HookLabCoordinator,
    private val gateway: NativeCoreGateway,
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<SplicerUiState>
) {
    private val manager = RuntimeFrameworkManager(app.applicationContext, gateway)

    fun loadFrameworks() {
        scope.launch {
            val st = uiState.value
            val list = withContext(Dispatchers.IO) {
                manager.loadAll(st.privilege.canExecShell, st.status.suFound, st.status.suPath)
            }
            uiState.update { it.copy(frameworks = list) }
        }
    }

    fun handle(action: SplicerAction): Boolean {
        when (action) {
            is SplicerAction.ToggleFrameworkEnabled -> updateFrameworkItem(action.kind) {
                if (!it.installed) it else it.copy(enabled = action.enable, lastStatus = if (action.enable) "Enabled" else "Disabled")
            }.also { persistFrameworks() }

            is SplicerAction.UpdateFrameworkVersion -> updateFrameworkItem(action.kind) {
                it.copy(targetVersionInput = action.version)
            }

            is SplicerAction.UpdateFrameworkCustomUrl -> updateFrameworkItem(action.kind) {
                it.copy(customUrl = action.url)
            }

            is SplicerAction.UpdateFrameworkPort -> updateFrameworkItem(action.kind) {
                it.copy(listenPort = action.port.coerceIn(1024, 65535))
            }.also { persistFrameworks() }

            is SplicerAction.SelectGadgetMode -> updateFrameworkItem(action.kind) {
                it.copy(gadgetMode = action.mode)
            }.also { persistFrameworks() }

            is SplicerAction.DownloadFramework -> downloadFramework(action.kind)
            is SplicerAction.InstallFrameworkFromUrl -> installFromUrl(action.kind, action.url)
            is SplicerAction.ImportFrameworkFromUri -> importFramework(action.rawUri)
            SplicerAction.CancelFrameworkImport -> uiState.update { it.copy(pendingFrameworkImportKind = "") }
            is SplicerAction.StartFrameworkServer -> startServer(action.kind)
            is SplicerAction.StopFrameworkServer -> stopServer(action.kind)
            is SplicerAction.ExportGadgetConfig -> exportGadgetConfig(action.kind)
            is SplicerAction.DeleteFramework -> deleteFramework(action.kind)
            else -> return false
        }
        return true
    }

    private fun installFromUrl(kind: FrameworkKind, rawUrl: String) {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            uiState.update { it.copy(bannerMessage = "Paste a valid download URL first", bannerIsError = true) }
            return
        }
        updateFrameworkItem(kind) { it.copy(customUrl = trimmed) }
        persistFrameworks()
        downloadFramework(kind)
    }

    private fun downloadFramework(kind: FrameworkKind) {
        val current = uiState.value.frameworks.firstOrNull { it.kind == kind } ?: return
        if (current.busy) return
        updateFrameworkItem(kind) { it.copy(busy = true, progressText = "Starting download...") }
        scope.launch {
            val (ok, nextItem) = withContext(Dispatchers.IO) {
                manager.downloadAndInstall(current) { prog ->
                    updateFrameworkItem(kind) { it.copy(progressText = prog) }
                }
            }
            updateFrameworkItem(kind) { nextItem }
            persistFrameworks()
            SplicerLogHub.log(LogCategory.ENGINE, "${kind.title}: ${nextItem.lastStatus}")
            uiState.update { it.copy(bannerMessage = nextItem.lastStatus, bannerIsError = !ok) }
        }
    }

    private fun importFramework(rawUri: String) {
        val kindId = uiState.value.pendingFrameworkImportKind
        val kind = FrameworkKind.fromId(kindId) ?: return
        val current = uiState.value.frameworks.firstOrNull { it.kind == kind } ?: return
        updateFrameworkItem(kind) { it.copy(busy = true, progressText = "Unpacking archive...") }
        scope.launch {
            val (ok, nextItem) = withContext(Dispatchers.IO) { manager.importFromUri(current, rawUri) }
            uiState.update { it.copy(pendingFrameworkImportKind = "") }
            updateFrameworkItem(kind) { nextItem.copy(busy = false, progressText = "") }
            persistFrameworks()
            SplicerLogHub.log(LogCategory.ENGINE, "${kind.title}: ${nextItem.lastStatus}")
            uiState.update { it.copy(bannerMessage = nextItem.lastStatus, bannerIsError = !ok) }
        }
    }

    private fun startServer(kind: FrameworkKind) {
        val st = uiState.value
        val item = st.frameworks.firstOrNull { it.kind == kind } ?: return
        scope.launch {
            val (ok, nextItem) = withContext(Dispatchers.IO) {
                manager.startServer(item, st.privilege.canExecShell, st.status.suFound, st.status.suPath)
            }
            updateFrameworkItem(kind) { nextItem }
            persistFrameworks()
            SplicerLogHub.log(LogCategory.DAEMON, "${kind.title}: ${nextItem.lastStatus}")
            uiState.update { it.copy(bannerMessage = nextItem.lastStatus, bannerIsError = !ok) }
        }
    }

    private fun stopServer(kind: FrameworkKind) {
        val st = uiState.value
        val item = st.frameworks.firstOrNull { it.kind == kind } ?: return
        scope.launch {
            val (_, nextItem) = withContext(Dispatchers.IO) {
                manager.stopServer(item, st.privilege.canExecShell, st.status.suFound, st.status.suPath)
            }
            updateFrameworkItem(kind) { nextItem }
            persistFrameworks()
            SplicerLogHub.log(LogCategory.DAEMON, "${kind.title}: stopped")
            uiState.update { it.copy(bannerMessage = "${kind.title} stopped", bannerIsError = false) }
        }
    }

    private fun exportGadgetConfig(kind: FrameworkKind) {
        val st = uiState.value
        val item = st.frameworks.firstOrNull { it.kind == kind } ?: return
        val pkg = st.selectedTarget?.packageName ?: "global"
        val scripts = if (pkg == "global") st.savedScripts else hookLab.bindingStore.resolveScriptsForPackage(pkg, st.savedScripts)
        val assets = listOf(
            "runtime/rt_core.js",
            "runtime/rt_compat.js",
            "runtime/rt_env.js",
            "runtime/rt_meta.js",
            "runtime/rt_cli.js"
        ).map { p -> runCatching { app.assets.open(p).bufferedReader().use { it.readText() } }.getOrDefault("") }

        scope.launch {
            val (ok, msg) = withContext(Dispatchers.IO) { manager.writeGadgetBundleFiles(item, pkg, scripts, assets) }
            updateFrameworkItem(kind) { it.copy(lastStatus = msg) }
            persistFrameworks()
            SplicerLogHub.log(LogCategory.ENGINE, msg)
            uiState.update { it.copy(bannerMessage = msg, bannerIsError = !ok) }
        }
    }

    private fun deleteFramework(kind: FrameworkKind) {
        val st = uiState.value
        val item = st.frameworks.firstOrNull { it.kind == kind } ?: return
        scope.launch {
            val cleared = withContext(Dispatchers.IO) {
                manager.deleteFramework(item, st.privilege.canExecShell, st.status.suFound, st.status.suPath)
            }
            updateFrameworkItem(kind) { cleared }
            persistFrameworks()
            SplicerLogHub.log(LogCategory.ENGINE, "${kind.title}: ${cleared.lastStatus}")
            uiState.update { it.copy(bannerMessage = cleared.lastStatus, bannerIsError = false) }
        }
    }

    private inline fun updateFrameworkItem(kind: FrameworkKind, transform: (FrameworkItemState) -> FrameworkItemState) {
        uiState.update { cur ->
            val next = cur.frameworks.map { if (it.kind == kind) transform(it) else it }
            cur.copy(frameworks = next)
        }
    }

    private fun persistFrameworks() {
        val snapshot = uiState.value.frameworks
        scope.launch(Dispatchers.IO) { manager.savePreferences(snapshot) }
    }
}
