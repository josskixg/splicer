package dev.splicer.josjis.ui

import dev.splicer.josjis.domain.AobScanResult
import dev.splicer.josjis.domain.ApkForensicsReport
import dev.splicer.josjis.domain.CodecInspection
import dev.splicer.josjis.domain.CodecWorkbench
import dev.splicer.josjis.domain.DaemonStatusInfo
import dev.splicer.josjis.domain.ElfAnalysisReport
import dev.splicer.josjis.domain.ElfAobReport
import dev.splicer.josjis.domain.ElfModuleInfo
import dev.splicer.josjis.domain.ElfStringHit
import dev.splicer.josjis.domain.ElfSymbolHit
import dev.splicer.josjis.domain.EngineStatus
import dev.splicer.josjis.domain.FrameworkItemState
import dev.splicer.josjis.domain.HexDumpReport
import dev.splicer.josjis.domain.HookBusState
import dev.splicer.josjis.domain.HookPresets
import dev.splicer.josjis.domain.HookScriptAnalyzer
import dev.splicer.josjis.domain.InstalledTargetApp
import dev.splicer.josjis.domain.JsSandboxResult
import dev.splicer.josjis.domain.McpServerState
import dev.splicer.josjis.domain.MethodSignatureHit
import dev.splicer.josjis.domain.OverlayFrameState
import dev.splicer.josjis.domain.SavedScriptItem
import dev.splicer.josjis.domain.ScriptAuditReport
import dev.splicer.josjis.domain.ScriptBindingSnapshot
import dev.splicer.josjis.domain.SelfSpliceResult
import dev.splicer.josjis.domain.SpliceLedgerItem
import dev.splicer.josjis.system.PrivilegeStatus
import dev.splicer.josjis.ui.theme.ThemeMode
import java.security.SecureRandom

/**
 * Immutable Single Source of Truth for the 5-tab Jetpack Compose Workstation UI.
 */
data class SplicerUiState(
    val activeMainTab: Int = 0,
    val showFrameworkPage: Boolean = false,
    val isScriptEditorOpen: Boolean = false,
    val activeLogsSubTab: Int = 0,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val showOnboarding: Boolean = false,
    val neutralLauncherAlias: Boolean = false,
    val nativeLoaded: Boolean = false,
    val status: EngineStatus = EngineStatus(),
    val privilege: PrivilegeStatus = PrivilegeStatus(),
    val modules: List<ElfModuleInfo> = emptyList(),
    val ledger: List<SpliceLedgerItem> = emptyList(),
    val hookBus: HookBusState = HookBusState(),
    val daemonStatus: DaemonStatusInfo = DaemonStatusInfo(),
    val overlayFrame: OverlayFrameState = OverlayFrameState(),
    val systemOverlayActive: Boolean = false,
    val overlayPermissionGranted: Boolean = false,
    val lastSpliceResult: SelfSpliceResult? = null,
    val aobQuery: String = "FD 7B ?? A9 FD 03 00 91 ?? ?? 00 F9",
    val lastAobResult: AobScanResult? = null,
    val targets: List<InstalledTargetApp> = emptyList(),
    val targetSearch: String = "",
    val includeSystemApps: Boolean = false,
    val selectedTarget: InstalledTargetApp? = null,
    val targetForensics: ApkForensicsReport? = null,
    val forensicsLoading: Boolean = false,
    val activeElfPath: String = "",
    val activeElfLabel: String = "",
    val elfReport: ElfAnalysisReport? = null,
    val elfSymbolFilter: String = "",
    val elfSymbols: List<ElfSymbolHit> = emptyList(),
    val elfStringFilter: String = "",
    val elfStrings: List<ElfStringHit> = emptyList(),
    val elfAobQuery: String = "FD 7B ?? A9",
    val elfAobReport: ElfAobReport? = null,
    val hexOffsetInput: String = "0x0",
    val hexDump: HexDumpReport? = null,
    val codecInput: String = "Splicer v0.1.0",
    val codecMode: String = "UTF8",
    val codecXorHex: String = "5A",
    val codecOutput: CodecInspection = CodecWorkbench.inspectInput("Splicer v0.1.0", "UTF8", "5A"),
    val selectedPresetId: String = HookPresets.all.first().id,
    val scriptName: String = HookPresets.all.first().id,
    val scriptTargetPackage: String = "",
    val scriptSource: String = HookPresets.all.first().code,
    val scriptAudit: ScriptAuditReport = HookScriptAnalyzer.analyze(HookPresets.all.first().code),
    val savedScripts: List<SavedScriptItem> = emptyList(),
    val scriptBindings: ScriptBindingSnapshot = ScriptBindingSnapshot(),
    val frameworks: List<FrameworkItemState> = emptyList(),
    val pendingFrameworkImportKind: String = "",
    val activeInjectPackage: String = "",
    val scriptStoreQuery: String = "",
    val pendingExportContent: String = "",
    val pendingExportFileName: String = "",
    val lastBundleSummary: String = "",
    val lastExportedBundlePath: String = "",
    val lastSandboxResult: JsSandboxResult? = null,
    val dexQuery: String = "MessageDigest",
    val dexHits: List<MethodSignatureHit> = emptyList(),
    val armedPackages: Set<String> = emptySet(),
    val deviceInfo: List<Pair<String, String>> = emptyList(),
    val daemonLogs: List<String> = emptyList(),
    val mcpPort: Int = 27182,
    val mcpApiKey: String = generateSecureHexKey(),
    val mcpState: McpServerState = McpServerState(),
    val lastLocalRpcResponse: String = "",
    val bannerMessage: String = "",
    val bannerIsError: Boolean = false
)

fun generateSecureHexKey(byteCount: Int = 24): String {
    val bytes = ByteArray(byteCount)
    SecureRandom().nextBytes(bytes)
    return bytes.joinToString("") { "%02x".format(it) }
}
