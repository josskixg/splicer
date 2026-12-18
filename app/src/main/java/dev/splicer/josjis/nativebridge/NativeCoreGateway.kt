package dev.splicer.josjis.nativebridge

import dev.splicer.josjis.domain.AobScanResult
import dev.splicer.josjis.domain.DaemonStatusInfo
import dev.splicer.josjis.domain.ElfAnalysisReport
import dev.splicer.josjis.domain.ElfAobReport
import dev.splicer.josjis.domain.ElfModuleInfo
import dev.splicer.josjis.domain.ElfStringHit
import dev.splicer.josjis.domain.ElfSymbolHit
import dev.splicer.josjis.domain.EngineStatus
import dev.splicer.josjis.domain.HexDumpReport
import dev.splicer.josjis.domain.HookBusState
import dev.splicer.josjis.domain.McpServerState
import dev.splicer.josjis.domain.MiniJson
import dev.splicer.josjis.domain.OverlayFrameState
import dev.splicer.josjis.domain.SelfSpliceResult
import dev.splicer.josjis.domain.SpliceLedgerItem

/**
 * Gateway Pattern: decouples UI/ViewModel from JNI static calls so state reducers
 * and coordinators can run deterministically against fake gateways in JVM unit tests.
 */
interface NativeCoreGateway {
    val isAvailable: Boolean
    fun probeStatus(): EngineStatus
    fun listModules(maxEntries: Int): List<ElfModuleInfo>
    fun runSelfSplice(): SelfSpliceResult
    fun scanAob(pattern: String): AobScanResult
    fun listLedger(): List<SpliceLedgerItem>
    fun startMcp(port: Int, apiKey: String): Boolean
    fun stopMcp()
    fun getMcpState(): McpServerState
    fun dispatchLocalMcp(requestBody: String): String
    fun getHookBusState(): HookBusState
    fun attachHookBusNode(targetSymbol: String, moduleId: String, priority: Int): Long
    fun clearHookBus(): Int
    fun queryDaemonStatus(): DaemonStatusInfo
    fun sendDaemonWatch(packageName: String): DaemonStatusInfo
    fun shutdownDaemon(): Boolean
    fun getOverlayFrame(): OverlayFrameState
    fun submitOverlaySample(label: String, colorHex: String): OverlayFrameState
    fun clearOverlayFrame()
    fun analyzeElfFile(path: String): ElfAnalysisReport
    fun listElfSymbols(path: String, filter: String): List<ElfSymbolHit>
    fun extractElfStrings(path: String, filter: String): List<ElfStringHit>
    fun scanElfAob(path: String, pattern: String): ElfAobReport
    fun dumpFileHex(path: String, offsetHex: String): HexDumpReport
    fun unpackXz(srcPath: String, dstPath: String): Pair<Boolean, String>
}

data class TelemetrySnapshot(
    val status: EngineStatus,
    val modules: List<ElfModuleInfo>,
    val ledger: List<SpliceLedgerItem>,
    val mcpState: McpServerState,
    val hookBus: HookBusState,
    val daemonStatus: DaemonStatusInfo,
    val overlayFrame: OverlayFrameState
)

fun NativeCoreGateway.loadFullTelemetrySnapshot(): TelemetrySnapshot = TelemetrySnapshot(
    status = probeStatus(),
    modules = listModules(40),
    ledger = listLedger(),
    mcpState = getMcpState(),
    hookBus = getHookBusState(),
    daemonStatus = queryDaemonStatus(),
    overlayFrame = getOverlayFrame()
)

object JniNativeCoreGateway : NativeCoreGateway {
    override val isAvailable: Boolean
        get() = SplicerNative.isLoaded

    override fun probeStatus(): EngineStatus =
        if (isAvailable) EngineStatus.fromJson(SplicerNative.getEngineStatusJson()) else EngineStatus()

    override fun listModules(maxEntries: Int): List<ElfModuleInfo> =
        if (isAvailable) ElfModuleInfo.listFromJson(SplicerNative.listProcessMapsJson(maxEntries)) else emptyList()

    override fun runSelfSplice(): SelfSpliceResult =
        if (isAvailable) {
            SelfSpliceResult.fromJson(SplicerNative.runSelfSplicePocJson())
        } else {
            SelfSpliceResult(
                ok = false, arch = "unavailable", ledgerId = 0, pageAddress = "0x0",
                pageSize = 0, baselineValue = 0, splicedValue = 0, restoredValue = 0,
                aobMatchOffset = -1, elapsedUs = 0, beforeHex = "", cutHex = "",
                afterHex = "", detail = "libsplicer.so not loaded"
            )
        }

    override fun scanAob(pattern: String): AobScanResult =
        if (isAvailable) {
            AobScanResult.fromJson(SplicerNative.runAobBenchmarkJson(pattern))
        } else {
            AobScanResult(false, pattern, 0, 0, 0, emptyList(), "libsplicer.so not loaded")
        }

    override fun listLedger(): List<SpliceLedgerItem> =
        if (isAvailable) SpliceLedgerItem.listFromJson(SplicerNative.getSpliceLedgerJson()) else emptyList()

    override fun startMcp(port: Int, apiKey: String): Boolean =
        if (isAvailable) SplicerNative.startMcpServer(port, apiKey) else false

    override fun stopMcp() {
        if (isAvailable) SplicerNative.stopMcpServer()
    }

    override fun getMcpState(): McpServerState =
        if (isAvailable) McpServerState.fromJson(SplicerNative.getMcpServerStateJson()) else McpServerState()

    override fun dispatchLocalMcp(requestBody: String): String =
        if (isAvailable) SplicerNative.dispatchLocalMcpRpc(requestBody) else """{"error":"libsplicer.so not loaded"}"""

    override fun getHookBusState(): HookBusState =
        if (isAvailable) HookBusState.fromJson(SplicerNative.getHookBusStateJson()) else HookBusState()

    override fun attachHookBusNode(targetSymbol: String, moduleId: String, priority: Int): Long =
        if (isAvailable) SplicerNative.attachHookBusNode(targetSymbol, moduleId, priority) else 0L

    override fun clearHookBus(): Int =
        if (isAvailable) SplicerNative.clearHookBus() else 0

    override fun queryDaemonStatus(): DaemonStatusInfo =
        if (isAvailable) {
            DaemonStatusInfo.fromJson(SplicerNative.sendDaemonIpcJson("""{"cmd":"status"}"""))
        } else {
            DaemonStatusInfo(error = "libsplicer.so not loaded")
        }

    override fun sendDaemonWatch(packageName: String): DaemonStatusInfo {
        if (!isAvailable) return DaemonStatusInfo(error = "libsplicer.so not loaded")
        val safePkg = packageName.replace("\"", "")
        val json = SplicerNative.sendDaemonIpcJson("""{"cmd":"watch_add","package":"$safePkg"}""")
        return DaemonStatusInfo.fromJson(json)
    }

    override fun shutdownDaemon(): Boolean =
        isAvailable && SplicerNative.sendDaemonIpcJson("""{"cmd":"shutdown"}""").contains("\"ok\":true")

    override fun getOverlayFrame(): OverlayFrameState =
        if (isAvailable) OverlayFrameState.fromJson(SplicerNative.getOverlayFrameJson()) else OverlayFrameState()

    override fun submitOverlaySample(label: String, colorHex: String): OverlayFrameState =
        if (isAvailable) {
            OverlayFrameState.fromJson(SplicerNative.submitOverlaySampleJson(label, colorHex))
        } else {
            OverlayFrameState()
        }

    override fun clearOverlayFrame() {
        if (isAvailable) SplicerNative.clearOverlayFrame()
    }

    override fun analyzeElfFile(path: String): ElfAnalysisReport =
        if (isAvailable) ElfAnalysisReport.fromJson(SplicerNative.analyzeElfFileJson(path))
        else ElfAnalysisReport(ok = false, path = path, error = "libsplicer.so not loaded")

    override fun listElfSymbols(path: String, filter: String): List<ElfSymbolHit> =
        if (isAvailable) ElfSymbolHit.listFromJson(SplicerNative.listElfSymbolsJson(path, filter))
        else emptyList()

    override fun extractElfStrings(path: String, filter: String): List<ElfStringHit> =
        if (isAvailable) ElfStringHit.listFromJson(SplicerNative.extractElfStringsJson(path, filter))
        else emptyList()

    override fun scanElfAob(path: String, pattern: String): ElfAobReport =
        if (isAvailable) ElfAobReport.fromJson(SplicerNative.scanElfAobJson(path, pattern))
        else ElfAobReport(ok = false, pattern = pattern, error = "libsplicer.so not loaded")

    override fun dumpFileHex(path: String, offsetHex: String): HexDumpReport =
        if (isAvailable) HexDumpReport.fromJson(SplicerNative.dumpFileHexJson(path, offsetHex))
        else HexDumpReport(ok = false, error = "libsplicer.so not loaded")

    override fun unpackXz(srcPath: String, dstPath: String): Pair<Boolean, String> {
        if (!isAvailable) return false to "libsplicer.so not loaded"
        val parsed = MiniJson.parseObject(SplicerNative.nativeUnpackXzJson(srcPath, dstPath))
        val ok = parsed["ok"] as? Boolean ?: false
        val bytes = (parsed["bytesOut"] as? Number)?.toLong() ?: 0L
        val err = parsed["error"] as? String ?: ""
        return if (ok) true to "Unpacked $bytes bytes" else false to err.ifBlank { "XZ unpack failed" }
    }
}
