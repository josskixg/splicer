package dev.splicer.josjis.domain

data class EngineStatus(
    val pid: Int = 0,
    val uid: Int = 0,
    val pageSize: Int = 4096,
    val abi: String = "unknown",
    val suFound: Boolean = false,
    val suPath: String = "",
    val kernelNodeFound: Boolean = false,
    val mappedModules: Int = 0,
    val elfModules: Int = 0,
    val activeSplices: Int = 0,
    val ledgerEntries: Int = 0
) {
    companion object {
        fun fromJson(json: String): EngineStatus {
            val m = MiniJson.parseObject(json)
            return EngineStatus(
                pid = m.int("pid"),
                uid = m.int("uid"),
                pageSize = m.int("pageSize", 4096),
                abi = m.str("abi", "unknown"),
                suFound = m.bool("suFound"),
                suPath = m.str("suPath"),
                kernelNodeFound = m.bool("kernelNodeFound"),
                mappedModules = m.int("mappedModules"),
                elfModules = m.int("elfModules"),
                activeSplices = m.int("activeSplices"),
                ledgerEntries = m.int("ledgerEntries")
            )
        }
    }
}

data class ElfModuleInfo(
    val path: String,
    val base: String,
    val size: Long,
    val segments: Int,
    val executable: Boolean,
    val validElf: Boolean,
    val elfBits: Int
) {
    val shortName: String
        get() = path.substringAfterLast('/')

    companion object {
        fun listFromJson(json: String): List<ElfModuleInfo> {
            return MiniJson.parseArray(json).mapNotNull { item ->
                @Suppress("UNCHECKED_CAST")
                val m = item as? Map<String, Any?> ?: return@mapNotNull null
                ElfModuleInfo(
                    path = m.str("path"),
                    base = m.str("base", "0x0"),
                    size = m.long("size"),
                    segments = m.int("segments"),
                    executable = m.bool("executable"),
                    validElf = m.bool("validElf"),
                    elfBits = m.int("elfBits")
                )
            }
        }
    }
}

data class SelfSpliceResult(
    val ok: Boolean,
    val arch: String,
    val ledgerId: Long,
    val pageAddress: String,
    val pageSize: Int,
    val baselineValue: Int,
    val splicedValue: Int,
    val restoredValue: Int,
    val aobMatchOffset: Long,
    val elapsedUs: Long,
    val beforeHex: String,
    val cutHex: String,
    val afterHex: String,
    val detail: String
) {
    companion object {
        fun fromJson(json: String): SelfSpliceResult {
            val m = MiniJson.parseObject(json)
            return SelfSpliceResult(
                ok = m.bool("ok"),
                arch = m.str("arch"),
                ledgerId = m.long("ledgerId"),
                pageAddress = m.str("pageAddress", "0x0"),
                pageSize = m.int("pageSize"),
                baselineValue = m.int("baselineValue"),
                splicedValue = m.int("splicedValue"),
                restoredValue = m.int("restoredValue"),
                aobMatchOffset = m.long("aobMatchOffset", -1L),
                elapsedUs = m.long("elapsedUs"),
                beforeHex = m.str("beforeHex"),
                cutHex = m.str("cutHex"),
                afterHex = m.str("afterHex"),
                detail = m.str("detail")
            )
        }
    }
}

data class AobScanResult(
    val ok: Boolean,
    val pattern: String,
    val arenaBytes: Int,
    val elapsedUs: Long,
    val hitCount: Int,
    val offsets: List<String>,
    val error: String
) {
    companion object {
        fun fromJson(json: String): AobScanResult {
            val m = MiniJson.parseObject(json)
            val offs = (m["offsets"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
            return AobScanResult(
                ok = m.bool("ok"),
                pattern = m.str("pattern"),
                arenaBytes = m.int("arenaBytes"),
                elapsedUs = m.long("elapsedUs"),
                hitCount = m.int("hitCount"),
                offsets = offs,
                error = m.str("error")
            )
        }
    }
}

data class SpliceLedgerItem(
    val id: Long,
    val label: String,
    val address: String,
    val originalHex: String,
    val patchedHex: String,
    val active: Boolean,
    val state: String
) {
    companion object {
        fun listFromJson(json: String): List<SpliceLedgerItem> {
            return MiniJson.parseArray(json).mapNotNull { item ->
                @Suppress("UNCHECKED_CAST")
                val m = item as? Map<String, Any?> ?: return@mapNotNull null
                SpliceLedgerItem(
                    id = m.long("id"),
                    label = m.str("label"),
                    address = m.str("address"),
                    originalHex = m.str("originalHex"),
                    patchedHex = m.str("patchedHex"),
                    active = m.bool("active"),
                    state = m.str("state")
                )
            }
        }
    }
}

data class McpServerState(
    val running: Boolean = false,
    val bindAddress: String = "127.0.0.1",
    val port: Int = 27182,
    val totalRequests: Long = 0,
    val rejectedAuth: Long = 0,
    val lastError: String = "",
    val logs: List<String> = emptyList()
) {
    companion object {
        fun fromJson(json: String): McpServerState {
            val m = MiniJson.parseObject(json)
            val logList = (m["logs"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
            return McpServerState(
                running = m.bool("running"),
                bindAddress = m.str("bindAddress", "127.0.0.1"),
                port = m.int("port", 27182),
                totalRequests = m.long("totalRequests"),
                rejectedAuth = m.long("rejectedAuth"),
                lastError = m.str("lastError"),
                logs = logList
            )
        }
    }
}

enum class InjectionMode(val title: String, val requirement: String) {
    PTRACE_MEMFD("Root APK Daemon (su)", "Standalone Root APK — no Magisk/Xposed module needed"),
    ZYGOTE_CN_PROC("Shizuku / ADB Non-Root", "UID 2000 Shell — observer + debuggable apps"),
    KERNEL_BRIDGE("GKI Kernel Bridge (/dev/splicer)", "Gated — requires /dev/splicer loaded")
}

data class InstalledTargetApp(
    val packageName: String,
    val label: String,
    val uid: Int,
    val nativeLibDir: String,
    val isSystemApp: Boolean,
    val targetSdk: Int,
    val isDebuggable: Boolean = false
)
