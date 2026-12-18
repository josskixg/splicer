package dev.splicer.josjis.ui

import dev.splicer.josjis.domain.ApkForensicsReport
import dev.splicer.josjis.domain.ApkNativeLibEntry
import dev.splicer.josjis.domain.ElfModuleInfo
import dev.splicer.josjis.domain.ElfSymbolHit
import dev.splicer.josjis.domain.FrameworkKind
import dev.splicer.josjis.domain.GadgetMode
import dev.splicer.josjis.domain.InstalledTargetApp
import dev.splicer.josjis.domain.SavedScriptItem

/**
 * MVI / Unidirectional Data Flow user intent hierarchy.
 */
sealed interface SplicerAction {
    data class SelectMainTab(val index: Int) : SplicerAction
    data object RefreshTelemetry : SplicerAction
    data object DismissBanner : SplicerAction
    data object CycleThemeMode : SplicerAction
    data object ExecuteSelfSplice : SplicerAction
    data class UpdateAobQuery(val pattern: String) : SplicerAction
    data object RunAobScan : SplicerAction

    data object AttachDemoHookBus : SplicerAction
    data object ClearHookBus : SplicerAction
    data object RequestShizukuPermission : SplicerAction
    data class OnShizukuPermissionResult(val granted: Boolean) : SplicerAction
    data object SubmitOverlaySample : SplicerAction
    data object ClearOverlay : SplicerAction
    data class ToggleSystemOverlay(val enable: Boolean) : SplicerAction
    data object RequestOverlayPermission : SplicerAction

    data class UpdateTargetSearch(val query: String) : SplicerAction
    data class SetIncludeSystemApps(val include: Boolean) : SplicerAction
    data class SelectTarget(val app: InstalledTargetApp) : SplicerAction
    data class InspectTargetForensics(val app: InstalledTargetApp) : SplicerAction
    data object CloseTargetForensics : SplicerAction
    data class AnalyzeApkNativeLib(val packageName: String, val lib: ApkNativeLibEntry) : SplicerAction
    data class AnalyzeInProcessModule(val mod: ElfModuleInfo) : SplicerAction

    data class UpdateElfSymbolFilter(val query: String) : SplicerAction
    data object SearchElfSymbols : SplicerAction
    data class UpdateElfStringFilter(val query: String) : SplicerAction
    data object SearchElfStrings : SplicerAction
    data class UpdateElfAobQuery(val pattern: String) : SplicerAction
    data object RunElfAobScan : SplicerAction
    data class UpdateHexOffset(val offsetHex: String) : SplicerAction
    data class LoadHexDump(val offsetHex: String) : SplicerAction
    data class GenerateHookFromSymbol(val libName: String, val sym: ElfSymbolHit) : SplicerAction
    data class UpdateCodecInput(val text: String) : SplicerAction
    data class SelectCodecMode(val mode: String) : SplicerAction
    data class UpdateCodecXorKey(val hex: String) : SplicerAction

    data class UpdateScriptName(val name: String) : SplicerAction
    data class UpdateScriptSource(val code: String) : SplicerAction
    data object SaveCurrentScript : SplicerAction
    data class LoadSavedScript(val item: SavedScriptItem) : SplicerAction
    data class DeleteSavedScript(val id: String) : SplicerAction
    data object BundleCurrentScript : SplicerAction
    data object ExportFridaBundle : SplicerAction
    data object RunScriptInSandbox : SplicerAction
    data object ImportBundledCatalog : SplicerAction
    data class UpdateDexQuery(val query: String) : SplicerAction
    data object RunDexSearch : SplicerAction
    data class InsertDexSnippet(val snippet: String) : SplicerAction
    data class HandleDeepLink(val rawUri: String) : SplicerAction
    data class ImportScriptsFromUris(val rawUris: List<String>) : SplicerAction
    data class ImportScriptFolderFromUri(val rawTreeUri: String) : SplicerAction
    data class RequestExportScriptToStorage(
        val scriptId: String? = null,
        val asFridaBundle: Boolean = false
    ) : SplicerAction
    data class CompleteExportScriptToUri(val rawTargetUri: String) : SplicerAction
    data object CancelPendingExport : SplicerAction
    data class CreateBlankScript(val name: String, val targetPackage: String = "") : SplicerAction
    data class RenameSavedScript(val oldId: String, val newName: String) : SplicerAction
    data class UpdateScriptTargetPackage(val targetPackage: String) : SplicerAction
    data class UpdateScriptStoreQuery(val query: String) : SplicerAction

    data class ToggleTargetArmed(val packageName: String) : SplicerAction
    data class LaunchTargetApp(val packageName: String) : SplicerAction
    data class OpenTargetAppInfo(val packageName: String) : SplicerAction
    data class ForceStopTargetApp(val packageName: String) : SplicerAction
    data class CreateScriptForTarget(val app: InstalledTargetApp) : SplicerAction
    data class ImportExternalElfFromUri(val rawUri: String) : SplicerAction

    data class ToggleMcpServer(val enabled: Boolean) : SplicerAction
    data object RotateMcpApiKey : SplicerAction
    data object TestLocalMcpSelfSplice : SplicerAction
    data class TestLocalMcpTool(val toolName: String) : SplicerAction
    data object RefreshDaemonLogs : SplicerAction
    data class SelectLogsSubTab(val index: Int) : SplicerAction
    data object OpenFrameworkTab : SplicerAction
    data object CloseFrameworkPage : SplicerAction
    data object CloseScriptEditor : SplicerAction
    data object RestoreStarterScripts : SplicerAction
    data object OpenMcpServerTab : SplicerAction
    data object ClearRuntimeLogs : SplicerAction
    data class ToggleNeutralLauncherAlias(val neutral: Boolean) : SplicerAction
    data object WipeTempAndLogs : SplicerAction

    data class ToggleAppScriptBinding(val packageName: String, val scriptId: String) : SplicerAction
    data class MoveAppScriptOrder(val packageName: String, val scriptId: String, val delta: Int) : SplicerAction
    data class ToggleGlobalScriptBinding(val scriptId: String) : SplicerAction
    data class RunTargetMultiScriptsInSandbox(val packageName: String) : SplicerAction
    data class ExportTargetMultiBundle(val packageName: String) : SplicerAction

    data class ToggleFrameworkEnabled(val kind: FrameworkKind, val enable: Boolean) : SplicerAction
    data class UpdateFrameworkVersion(val kind: FrameworkKind, val version: String) : SplicerAction
    data class UpdateFrameworkCustomUrl(val kind: FrameworkKind, val url: String) : SplicerAction
    data class UpdateFrameworkPort(val kind: FrameworkKind, val port: Int) : SplicerAction
    data class SelectGadgetMode(val kind: FrameworkKind, val mode: GadgetMode) : SplicerAction
    data class DownloadFramework(val kind: FrameworkKind) : SplicerAction
    data class RequestImportFramework(val kind: FrameworkKind) : SplicerAction
    data class ImportFrameworkFromUri(val rawUri: String) : SplicerAction
    data object CancelFrameworkImport : SplicerAction
    data class StartFrameworkServer(val kind: FrameworkKind) : SplicerAction
    data class StopFrameworkServer(val kind: FrameworkKind) : SplicerAction
    data class ExportGadgetConfig(val kind: FrameworkKind) : SplicerAction
    data class DeleteFramework(val kind: FrameworkKind) : SplicerAction
    data class InstallFrameworkFromUrl(val kind: FrameworkKind, val url: String) : SplicerAction
    data class ImportScriptFromUrl(val url: String, val customName: String = "") : SplicerAction
    data class CreateEngineScriptForTarget(val report: ApkForensicsReport) : SplicerAction
    data class InjectTargetOnDevice(val packageName: String) : SplicerAction
    data object StopOnDeviceInjection : SplicerAction
    data object OpenOnboardingGuide : SplicerAction
    data object DismissOnboardingGuide : SplicerAction
    data class FinishOnboardingAndJump(val tabIndex: Int, val openFramework: Boolean = false) : SplicerAction
}
