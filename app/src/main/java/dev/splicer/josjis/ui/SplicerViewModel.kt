package dev.splicer.josjis.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import dev.splicer.josjis.domain.HookLabCoordinator
import dev.splicer.josjis.domain.LogCategory
import dev.splicer.josjis.domain.SplicerLogHub
import dev.splicer.josjis.domain.TargetAppScanner
import dev.splicer.josjis.nativebridge.JniNativeCoreGateway
import dev.splicer.josjis.nativebridge.NativeCoreGateway
import dev.splicer.josjis.nativebridge.loadFullTelemetrySnapshot
import dev.splicer.josjis.overlay.SplicerOverlayService
import dev.splicer.josjis.system.LauncherAliasController
import dev.splicer.josjis.system.PrivilegeController
import dev.splicer.josjis.system.ShizukuShellClient
import dev.splicer.josjis.system.SplicerPrefsStore
import dev.splicer.josjis.system.TargetAppController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Unidirectional Data Flow (MVI) coordinator delegating native calls to NativeCoreGateway,
 * Hook Lab workflows to HookLabActionDelegate, daemon actions to DaemonActionDelegate,
 * and binary/APK forensics to BinaryActionDelegate.
 */
class SplicerViewModel(application: Application) : AndroidViewModel(application) {

    private val gateway: NativeCoreGateway = JniNativeCoreGateway
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _uiState = MutableStateFlow(SplicerUiState(nativeLoaded = gateway.isAvailable))
    private val hookLabCoordinator = HookLabCoordinator(application.applicationContext)
    private val hookLabDelegate = HookLabActionDelegate(hookLabCoordinator, gateway, scope, _uiState)
    private val hookStorageDelegate = HookLabStorageDelegate(hookLabCoordinator, scope, _uiState)
    private val daemonDelegate = DaemonActionDelegate(application, gateway, scope, _uiState)
    private val binaryDelegate = BinaryActionDelegate(application, gateway, scope, _uiState)
    private val frameworkDelegate = FrameworkActionDelegate(application, hookLabCoordinator, gateway, scope, _uiState)
    private val targetScriptDelegate = TargetScriptDelegate(application, hookLabCoordinator, scope, _uiState)

    val uiState: StateFlow<SplicerUiState> = _uiState.asStateFlow()

    init {
        _uiState.update {
            it.copy(
                neutralLauncherAlias = LauncherAliasController.isNeutralEnabled(application),
                themeMode = SplicerPrefsStore.loadThemeMode(application),
                showOnboarding = !SplicerPrefsStore.isOnboardingDone(application)
            )
        }
        refreshNativeTelemetry()
        loadInstalledTargets()
        daemonDelegate.loadArmedTargets()
        hookLabDelegate.reloadSavedScripts()
        hookLabDelegate.runDexSearch()
        frameworkDelegate.loadFrameworks()
        scope.launch {
            SplicerOverlayService.isRunningFlow.collect { running ->
                _uiState.update { it.copy(systemOverlayActive = running) }
            }
        }
        scope.launch {
            ShizukuShellClient.state.collect {
                daemonDelegate.refreshPrivilege(_uiState.value.status)
            }
        }
    }

    fun handleSharedScriptText(rawText: String) {
        hookStorageDelegate.handleSharedText(rawText)
    }

    fun onAction(action: SplicerAction) {
        if (action is SplicerAction.RequestImportFramework) {
            _uiState.update { it.copy(pendingFrameworkImportKind = action.kind.id) }
            return
        }
        if (daemonDelegate.handleUiPrefsAction(action) ||
            frameworkDelegate.handle(action) ||
            targetScriptDelegate.handle(action)
        ) return
        when (action) {
            is SplicerAction.SelectMainTab -> _uiState.update { it.copy(activeMainTab = action.index.coerceIn(0, 4), showFrameworkPage = false) }
            SplicerAction.RefreshTelemetry -> refreshNativeTelemetry()
            SplicerAction.DismissBanner -> _uiState.update { it.copy(bannerMessage = "", bannerIsError = false) }
            SplicerAction.ExecuteSelfSplice -> executeSelfSplicePoC()
            is SplicerAction.UpdateAobQuery -> _uiState.update { it.copy(aobQuery = action.pattern) }
            SplicerAction.RunAobScan -> runAobScan()
            SplicerAction.AttachDemoHookBus -> attachDemoHookBus()
            SplicerAction.ClearHookBus -> clearHookBus()
            SplicerAction.RequestShizukuPermission -> daemonDelegate.requestShizukuPermission()
            is SplicerAction.OnShizukuPermissionResult -> onShizukuPermResult(action.granted)
            SplicerAction.SubmitOverlaySample -> daemonDelegate.submitOverlaySample()
            SplicerAction.ClearOverlay -> daemonDelegate.clearOverlay()
            is SplicerAction.ToggleSystemOverlay -> daemonDelegate.toggleSystemOverlay(action.enable)
            SplicerAction.RequestOverlayPermission -> SplicerOverlayService.openOverlaySettings(getApplication())
            is SplicerAction.UpdateTargetSearch -> _uiState.update { it.copy(targetSearch = action.query) }
            is SplicerAction.SetIncludeSystemApps -> _uiState.update { it.copy(includeSystemApps = action.include) }
            is SplicerAction.SelectTarget -> _uiState.update { it.copy(selectedTarget = action.app) }
            is SplicerAction.InspectTargetForensics -> binaryDelegate.inspectTargetForensics(action.app)
            SplicerAction.CloseTargetForensics -> binaryDelegate.closeTargetForensics()
            is SplicerAction.AnalyzeApkNativeLib -> binaryDelegate.analyzeApkNativeLib(action.packageName, action.lib)
            is SplicerAction.AnalyzeInProcessModule -> binaryDelegate.analyzeInProcessModule(action.mod)
            is SplicerAction.UpdateElfSymbolFilter -> _uiState.update { it.copy(elfSymbolFilter = action.query) }
            SplicerAction.SearchElfSymbols -> binaryDelegate.searchElfSymbols()
            is SplicerAction.UpdateElfStringFilter -> _uiState.update { it.copy(elfStringFilter = action.query) }
            SplicerAction.SearchElfStrings -> binaryDelegate.searchElfStrings()
            is SplicerAction.UpdateElfAobQuery -> _uiState.update { it.copy(elfAobQuery = action.pattern) }
            SplicerAction.RunElfAobScan -> binaryDelegate.runElfAobScan()
            is SplicerAction.UpdateHexOffset -> _uiState.update { it.copy(hexOffsetInput = action.offsetHex) }
            is SplicerAction.LoadHexDump -> binaryDelegate.loadHexDump(action.offsetHex)
            is SplicerAction.GenerateHookFromSymbol -> binaryDelegate.generateHookFromSymbol(action.libName, action.sym)
            is SplicerAction.UpdateCodecInput -> binaryDelegate.updateCodec(input = action.text)
            is SplicerAction.SelectCodecMode -> binaryDelegate.updateCodec(mode = action.mode)
            is SplicerAction.UpdateCodecXorKey -> binaryDelegate.updateCodec(xorHex = action.hex)
            is SplicerAction.UpdateScriptName -> _uiState.update { it.copy(scriptName = action.name) }
            is SplicerAction.UpdateScriptSource -> hookLabDelegate.updateScriptSource(action.code)
            SplicerAction.SaveCurrentScript -> hookLabDelegate.saveCurrentScript()
            is SplicerAction.LoadSavedScript -> hookLabDelegate.loadSavedScript(action.item)
            is SplicerAction.DeleteSavedScript -> hookLabDelegate.deleteSavedScript(action.id)
            SplicerAction.BundleCurrentScript -> hookLabDelegate.bundleCurrentScript()
            SplicerAction.ExportFridaBundle -> hookLabDelegate.exportFridaBundle()
            SplicerAction.RunScriptInSandbox -> hookLabDelegate.runScriptInSandbox()
            SplicerAction.ImportBundledCatalog -> hookLabDelegate.importBundledCatalog()
            is SplicerAction.UpdateDexQuery -> _uiState.update { it.copy(dexQuery = action.query) }
            SplicerAction.RunDexSearch -> hookLabDelegate.runDexSearch()
            is SplicerAction.InsertDexSnippet -> hookLabDelegate.insertDexSnippet(action.snippet)
            is SplicerAction.HandleDeepLink -> hookLabDelegate.handleDeepLink(action.rawUri)
            is SplicerAction.ImportScriptsFromUris -> hookStorageDelegate.importFromUris(action.rawUris)
            is SplicerAction.ImportScriptFromUrl -> hookStorageDelegate.importFromUrl(action.url, action.customName)
            is SplicerAction.ImportScriptFolderFromUri -> hookStorageDelegate.importFromFolderUri(action.rawTreeUri)
            is SplicerAction.RequestExportScriptToStorage ->
                hookStorageDelegate.prepareExportToStorage(action.scriptId, action.asFridaBundle)
            is SplicerAction.CompleteExportScriptToUri -> hookStorageDelegate.completeExportToUri(action.rawTargetUri)
            SplicerAction.CancelPendingExport -> hookStorageDelegate.cancelPendingExport()
            is SplicerAction.CreateBlankScript -> hookStorageDelegate.createBlankScript(action.name, action.targetPackage)
            is SplicerAction.RenameSavedScript -> hookStorageDelegate.renameSavedScript(action.oldId, action.newName)
            is SplicerAction.UpdateScriptTargetPackage -> _uiState.update { it.copy(scriptTargetPackage = action.targetPackage) }
            is SplicerAction.UpdateScriptStoreQuery -> _uiState.update { it.copy(scriptStoreQuery = action.query) }
            is SplicerAction.ToggleTargetArmed -> daemonDelegate.toggleTargetArmed(action.packageName)
            is SplicerAction.LaunchTargetApp -> {
                if (_uiState.value.scriptBindings.effectiveScriptIds(action.packageName).isNotEmpty()) {
                    targetScriptDelegate.handle(SplicerAction.ExportTargetMultiBundle(action.packageName))
                }
                daemonDelegate.launchTargetApp(action.packageName)
            }
            is SplicerAction.OpenTargetAppInfo -> daemonDelegate.openTargetAppInfo(action.packageName)
            is SplicerAction.ForceStopTargetApp -> daemonDelegate.forceStopTargetApp(action.packageName)
            is SplicerAction.CreateScriptForTarget -> hookStorageDelegate.createScriptForTarget(action.app)
            is SplicerAction.CreateEngineScriptForTarget -> hookStorageDelegate.createEngineScriptForTarget(action.report)
            is SplicerAction.ImportExternalElfFromUri -> binaryDelegate.importExternalElfFromUri(action.rawUri)
            is SplicerAction.ToggleMcpServer -> toggleMcpServer(action.enabled)
            SplicerAction.RotateMcpApiKey -> rotateMcpApiKey()
            SplicerAction.TestLocalMcpSelfSplice -> dispatchLocalMcpTool("splicer_self_splice")
            is SplicerAction.TestLocalMcpTool -> dispatchLocalMcpTool(action.toolName)
            SplicerAction.RefreshDaemonLogs -> daemonDelegate.refreshDaemonLogs()
            is SplicerAction.SelectLogsSubTab -> _uiState.update { it.copy(activeLogsSubTab = action.index.coerceIn(0, 2)) }
            SplicerAction.OpenFrameworkTab -> _uiState.update { it.copy(activeMainTab = 0, showFrameworkPage = true) }
            SplicerAction.CloseFrameworkPage -> _uiState.update { it.copy(showFrameworkPage = false) }
            SplicerAction.CloseScriptEditor -> _uiState.update { it.copy(isScriptEditorOpen = false) }
            SplicerAction.RestoreStarterScripts -> hookLabDelegate.restoreStarterScripts()
            SplicerAction.OpenMcpServerTab -> _uiState.update { it.copy(activeMainTab = 4, activeLogsSubTab = 2) }
            SplicerAction.ClearRuntimeLogs -> {
                SplicerLogHub.clear()
                _uiState.update { it.copy(bannerMessage = "Cleared runtime log buffer", bannerIsError = false) }
            }
            is SplicerAction.ToggleNeutralLauncherAlias -> daemonDelegate.toggleNeutralLauncher(action.neutral)
            SplicerAction.WipeTempAndLogs -> daemonDelegate.wipeTempAndLogs()
            else -> Unit
        }
    }

    private fun onShizukuPermResult(granted: Boolean) {
        daemonDelegate.refreshPrivilege(_uiState.value.status)
        _uiState.update {
            it.copy(
                bannerMessage = if (granted) "Shizuku UID 2000 permission granted" else "Shizuku permission denied",
                bannerIsError = !granted
            )
        }
    }

    private fun refreshNativeTelemetry() {
        val ctx = getApplication<Application>()
        val canOverlay = SplicerOverlayService.canDrawOverlays(ctx)
        val overlayActive = SplicerOverlayService.isRunning
        if (!gateway.isAvailable) {
            val priv = PrivilegeController.probe(ctx, false, "")
            _uiState.update {
                it.copy(
                    privilege = priv,
                    overlayPermissionGranted = canOverlay,
                    systemOverlayActive = overlayActive,
                    bannerMessage = "libsplicer.so unavailable on this runtime",
                    bannerIsError = true
                )
            }
            return
        }
        scope.launch {
            val snap = withContext(Dispatchers.IO) { gateway.loadFullTelemetrySnapshot() }
            val priv = withContext(Dispatchers.IO) { PrivilegeController.probe(ctx, snap.status.suFound, snap.status.suPath) }
            _uiState.update {
                it.copy(
                    status = snap.status,
                    privilege = priv,
                    deviceInfo = TargetAppController.readDeviceSummary(snap.status),
                    modules = snap.modules,
                    ledger = snap.ledger,
                    mcpState = snap.mcpState,
                    hookBus = snap.hookBus,
                    daemonStatus = snap.daemonStatus,
                    overlayFrame = SplicerOverlayService.sandboxFrameOverride ?: snap.overlayFrame,
                    overlayPermissionGranted = canOverlay,
                    systemOverlayActive = overlayActive
                )
            }
            if (SplicerLogHub.entries.value.isEmpty()) {
                SplicerLogHub.log(
                    LogCategory.ENGINE,
                    "Ready abi=${snap.status.abi} elf=${snap.status.elfModules}/${snap.status.mappedModules} tier=${priv.activeTier.name}"
                )
            }
            binaryDelegate.autoLoadDefaultElf(snap.modules)
        }
    }

    private fun executeSelfSplicePoC() {
        if (!gateway.isAvailable) return
        scope.launch {
            val (res, st, led) = withContext(Dispatchers.IO) {
                Triple(gateway.runSelfSplice(), gateway.probeStatus(), gateway.listLedger())
            }
            SplicerLogHub.log(
                LogCategory.ENGINE,
                "Self-Splice ok=${res.ok} ret=${res.baselineValue}->${res.splicedValue}->${res.restoredValue} (${res.elapsedUs}us)"
            )
            _uiState.update { it.copy(lastSpliceResult = res, status = st, ledger = led, bannerMessage = res.detail, bannerIsError = !res.ok) }
        }
    }

    private fun runAobScan() {
        if (!gateway.isAvailable) return
        val query = _uiState.value.aobQuery.trim()
        scope.launch {
            val res = withContext(Dispatchers.IO) { gateway.scanAob(query) }
            SplicerLogHub.log(LogCategory.ENGINE, if (res.ok) "AOB '$query' -> ${res.hitCount} hit(s)" else "AOB error: ${res.error}")
            _uiState.update {
                it.copy(lastAobResult = res, bannerMessage = if (res.ok) "AOB matched ${res.hitCount} site(s)" else res.error, bannerIsError = !res.ok)
            }
        }
    }

    private fun attachDemoHookBus() {
        if (!gateway.isAvailable) return
        scope.launch {
            val bus = withContext(Dispatchers.IO) {
                gateway.attachHookBusNode("java.io.File.exists", "audit_guard", 10)
                gateway.attachHookBusNode("java.io.File.exists", "telemetry_tap", 20)
                gateway.getHookBusState()
            }
            _uiState.update { it.copy(hookBus = bus, bannerMessage = "Unified Hook Bus active (${bus.activeCount} chained)", bannerIsError = false) }
        }
    }

    private fun clearHookBus() {
        if (!gateway.isAvailable) return
        scope.launch {
            val (count, bus) = withContext(Dispatchers.IO) { gateway.clearHookBus() to gateway.getHookBusState() }
            _uiState.update { it.copy(hookBus = bus, bannerMessage = "Detached $count Unified Hook Bus node(s)", bannerIsError = false) }
        }
    }

    private fun loadInstalledTargets() {
        scope.launch {
            val list = withContext(Dispatchers.IO) { TargetAppScanner.listInstalledTargets(getApplication()) }
            _uiState.update { cur ->
                cur.copy(targets = list, selectedTarget = cur.selectedTarget ?: list.firstOrNull { !it.isSystemApp } ?: list.firstOrNull())
            }
        }
    }

    private fun rotateMcpApiKey() {
        val nextKey = generateSecureHexKey()
        val wasRunning = _uiState.value.mcpState.running
        val port = _uiState.value.mcpPort
        _uiState.update { it.copy(mcpApiKey = nextKey) }
        if (wasRunning && gateway.isAvailable) {
            scope.launch {
                val st = withContext(Dispatchers.IO) {
                    gateway.startMcp(port, nextKey)
                    gateway.getMcpState()
                }
                _uiState.update { it.copy(mcpState = st, bannerMessage = "Rotated 192-bit X-Api-Key on 127.0.0.1:$port", bannerIsError = false) }
            }
        }
    }

    private fun toggleMcpServer(enable: Boolean) {
        if (!gateway.isAvailable) return
        val port = _uiState.value.mcpPort
        val key = _uiState.value.mcpApiKey
        scope.launch {
            val st = withContext(Dispatchers.IO) {
                if (enable) gateway.startMcp(port, key) else gateway.stopMcp()
                gateway.getMcpState()
            }
            SplicerLogHub.log(LogCategory.MCP, if (st.running) "Loopback MCP live 127.0.0.1:${st.port}" else "MCP stopped")
            _uiState.update {
                it.copy(
                    mcpState = st,
                    bannerMessage = when {
                        st.running -> "splicer-mcp active on 127.0.0.1:${st.port}"
                        st.lastError.isNotEmpty() -> "MCP error: ${st.lastError}"
                        else -> "splicer-mcp stopped"
                    },
                    bannerIsError = st.lastError.isNotEmpty()
                )
            }
        }
    }

    private fun dispatchLocalMcpTool(toolName: String) {
        if (!gateway.isAvailable) return
        scope.launch {
            val req = """{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"$toolName","arguments":{}}}"""
            val (rpcOut, st, led) = withContext(Dispatchers.IO) {
                Triple(gateway.dispatchLocalMcp(req), gateway.probeStatus(), gateway.listLedger())
            }
            SplicerLogHub.log(LogCategory.MCP, "Local RPC tools/call '$toolName'")
            _uiState.update { it.copy(lastLocalRpcResponse = rpcOut, status = st, ledger = led, bannerMessage = "Dispatched `$toolName`", bannerIsError = false) }
        }
    }

    override fun onCleared() {
        runCatching { gateway.stopMcp() }
        scope.cancel()
        super.onCleared()
    }
}
