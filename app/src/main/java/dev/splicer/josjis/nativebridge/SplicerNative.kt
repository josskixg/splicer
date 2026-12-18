package dev.splicer.josjis.nativebridge

object SplicerNative {
    val isLoaded: Boolean = try {
        System.loadLibrary("splicer")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    external fun getEngineStatusJson(): String
    external fun listProcessMapsJson(maxEntries: Int): String
    external fun runSelfSplicePocJson(): String
    external fun runAobBenchmarkJson(customPattern: String): String
    external fun getSpliceLedgerJson(): String
    external fun startMcpServer(port: Int, apiKey: String): Boolean
    external fun stopMcpServer()
    external fun getMcpServerStateJson(): String
    external fun dispatchLocalMcpRpc(requestBody: String): String

    external fun getHookBusStateJson(): String
    external fun attachHookBusNode(targetSymbol: String, moduleId: String, priority: Int): Long
    external fun clearHookBus(): Int
    external fun sendDaemonIpcJson(requestJson: String): String
    external fun getOverlayFrameJson(): String
    external fun submitOverlaySampleJson(label: String, colorHex: String): String
    external fun clearOverlayFrame()
    external fun analyzeElfFileJson(path: String): String
    external fun listElfSymbolsJson(path: String, filter: String): String
    external fun extractElfStringsJson(path: String, filter: String): String
    external fun scanElfAobJson(path: String, pattern: String): String
    external fun dumpFileHexJson(path: String, offsetHex: String): String
    external fun nativeUnpackXzJson(srcPath: String, dstPath: String): String
}
