package dev.splicer.josjis.ui

import android.app.Application
import dev.splicer.josjis.domain.ApkForensicsAnalyzer
import dev.splicer.josjis.domain.ApkNativeLibEntry
import dev.splicer.josjis.domain.CodecWorkbench
import dev.splicer.josjis.domain.ElfModuleInfo
import dev.splicer.josjis.domain.ElfSymbolHit
import dev.splicer.josjis.domain.HookScriptAnalyzer
import dev.splicer.josjis.domain.InstalledTargetApp
import dev.splicer.josjis.domain.LogCategory
import dev.splicer.josjis.domain.ScriptStorageIo
import dev.splicer.josjis.domain.SplicerLogHub
import dev.splicer.josjis.nativebridge.NativeCoreGateway
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Handles APK/Engine Forensics, C++20 ELF64/32 Dissector, Hex Dump, and Codec Workbench actions.
 */
internal class BinaryActionDelegate(
    private val app: Application,
    private val gateway: NativeCoreGateway,
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<SplicerUiState>
) {
    fun autoLoadDefaultElf(modules: List<ElfModuleInfo>) {
        if (uiState.value.activeElfPath.isNotEmpty() || !gateway.isAvailable) return
        val candidate = modules.firstOrNull { it.path.endsWith("libsplicer.so") && File(it.path).canRead() }
            ?: modules.firstOrNull { it.validElf && File(it.path).canRead() }
            ?: return
        dissectFile(candidate.path, candidate.shortName, switchTab = false)
    }

    fun inspectTargetForensics(target: InstalledTargetApp) {
        uiState.update { it.copy(selectedTarget = target, forensicsLoading = true) }
        scope.launch {
            val report = withContext(Dispatchers.IO) {
                ApkForensicsAnalyzer.analyzeInstalledApp(app, target.packageName)
            }
            uiState.update { it.copy(targetForensics = report, forensicsLoading = false) }
        }
    }

    fun closeTargetForensics() {
        uiState.update { it.copy(targetForensics = null, forensicsLoading = false) }
    }

    fun analyzeApkNativeLib(packageName: String, lib: ApkNativeLibEntry) {
        uiState.update { it.copy(forensicsLoading = true) }
        scope.launch {
            val extracted = withContext(Dispatchers.IO) {
                ApkForensicsAnalyzer.extractNativeLibToCache(app, packageName, lib.zipEntryPath)
            }
            if (extracted == null) {
                uiState.update {
                    it.copy(
                        forensicsLoading = false,
                        bannerMessage = "Failed to extract ${lib.name} from APK",
                        bannerIsError = true
                    )
                }
                return@launch
            }
            uiState.update { it.copy(targetForensics = null, forensicsLoading = false) }
            dissectFile(extracted.absolutePath, "${lib.name} (${lib.abi})", switchTab = true)
        }
    }

    fun analyzeInProcessModule(mod: ElfModuleInfo) {
        dissectFile(mod.path, mod.shortName, switchTab = true)
    }

    fun importExternalElfFromUri(rawUri: String) {
        uiState.update { it.copy(forensicsLoading = true) }
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                ScriptStorageIo.stageExternalElfToCache(app, rawUri)
            }
            res.fold(
                onSuccess = { (file, displayName) ->
                    uiState.update { it.copy(forensicsLoading = false) }
                    dissectFile(file.absolutePath, displayName, switchTab = true)
                },
                onFailure = { err ->
                    uiState.update {
                        it.copy(
                            forensicsLoading = false,
                            bannerMessage = err.message ?: "Failed to stage ELF file",
                            bannerIsError = true
                        )
                    }
                }
            )
        }
    }

    private fun dissectFile(path: String, label: String, switchTab: Boolean) {
        if (!gateway.isAvailable) return
        val symFilter = uiState.value.elfSymbolFilter
        val strFilter = uiState.value.elfStringFilter
        scope.launch {
            val bundle = withContext(Dispatchers.IO) {
                val report = gateway.analyzeElfFile(path)
                val syms = gateway.listElfSymbols(path, symFilter)
                val strs = gateway.extractElfStrings(path, strFilter)
                val hex = gateway.dumpFileHex(path, "0x0")
                arrayOf(report, syms, strs, hex)
            }
            @Suppress("UNCHECKED_CAST")
            val report = bundle[0] as dev.splicer.josjis.domain.ElfAnalysisReport
            @Suppress("UNCHECKED_CAST")
            val syms = bundle[1] as List<ElfSymbolHit>
            @Suppress("UNCHECKED_CAST")
            val strs = bundle[2] as List<dev.splicer.josjis.domain.ElfStringHit>
            val hex = bundle[3] as dev.splicer.josjis.domain.HexDumpReport

            if (switchTab) {
                SplicerLogHub.log(LogCategory.ENGINE, "Dissected $label (${report.arch} ${report.bits}-bit, exp=${report.exportCount})")
            }
            uiState.update { cur ->
                cur.copy(
                    activeMainTab = if (switchTab) 3 else cur.activeMainTab,
                    activeElfPath = path,
                    activeElfLabel = label,
                    elfReport = report,
                    elfSymbols = syms,
                    elfStrings = strs,
                    hexOffsetInput = "0x0",
                    hexDump = hex,
                    elfAobReport = null,
                    bannerMessage = if (switchTab) "Dissected $label (${report.arch} ${report.bits}-bit)" else cur.bannerMessage,
                    bannerIsError = if (switchTab) !report.ok else cur.bannerIsError
                )
            }
        }
    }

    fun searchElfSymbols() {
        val path = uiState.value.activeElfPath
        if (path.isBlank() || !gateway.isAvailable) return
        val filter = uiState.value.elfSymbolFilter
        scope.launch {
            val syms = withContext(Dispatchers.IO) { gateway.listElfSymbols(path, filter) }
            uiState.update { it.copy(elfSymbols = syms) }
        }
    }

    fun searchElfStrings() {
        val path = uiState.value.activeElfPath
        if (path.isBlank() || !gateway.isAvailable) return
        val filter = uiState.value.elfStringFilter
        scope.launch {
            val strs = withContext(Dispatchers.IO) { gateway.extractElfStrings(path, filter) }
            uiState.update { it.copy(elfStrings = strs) }
        }
    }

    fun runElfAobScan() {
        val path = uiState.value.activeElfPath
        if (path.isBlank() || !gateway.isAvailable) return
        val pat = uiState.value.elfAobQuery.trim()
        scope.launch {
            val res = withContext(Dispatchers.IO) { gateway.scanElfAob(path, pat) }
            uiState.update {
                it.copy(
                    elfAobReport = res,
                    bannerMessage = if (res.ok) "ELF AOB matched ${res.hitCount} offset(s)" else res.error,
                    bannerIsError = !res.ok
                )
            }
        }
    }

    fun loadHexDump(offsetHex: String) {
        val path = uiState.value.activeElfPath
        if (path.isBlank() || !gateway.isAvailable) return
        scope.launch {
            val dump = withContext(Dispatchers.IO) { gateway.dumpFileHex(path, offsetHex) }
            uiState.update {
                it.copy(
                    hexOffsetInput = dump.offset.ifBlank { offsetHex },
                    hexDump = dump,
                    bannerIsError = !dump.ok,
                    bannerMessage = if (!dump.ok) dump.error else it.bannerMessage
                )
            }
        }
    }

    fun generateHookFromSymbol(libName: String, sym: ElfSymbolHit) {
        val cleanLib = libName.substringBefore(' ').ifBlank { "libtarget.so" }
        val code = buildString {
            appendLine("// Generated from ELF Dissector: $cleanLib :: ${sym.name} (${sym.direction})")
            appendLine("const base = Module.findBaseAddress(\"$cleanLib\");")
            appendLine("const exportPtr = Module.findExportByName(\"$cleanLib\", \"${sym.name}\") || (base ? base.add(ptr(\"${sym.rva}\")) : null);")
            appendLine("if (exportPtr && !exportPtr.isNull()) {")
            appendLine("    Interceptor.attach(exportPtr, {")
            appendLine("        onEnter(args) { console.log(\"[${sym.name}] enter @ \" + exportPtr); },")
            appendLine("        onLeave(retval) { console.log(\"[${sym.name}] leave -> \" + retval); }")
            appendLine("    });")
            appendLine("}")
        }.trimEnd()

        val safeName = "hook_${sym.name.replace(Regex("[^a-zA-Z0-9_]+"), "_").take(24)}"
        uiState.update {
            it.copy(
                activeMainTab = 2,
                isScriptEditorOpen = true,
                scriptName = safeName,
                scriptSource = code,
                scriptAudit = HookScriptAnalyzer.analyze(code),
                bannerMessage = "Generated hook template for ${sym.name} (${sym.rva})",
                bannerIsError = false
            )
        }
    }

    fun updateCodec(input: String? = null, mode: String? = null, xorHex: String? = null) {
        uiState.update { cur ->
            val nextIn = input ?: cur.codecInput
            val nextMode = mode ?: cur.codecMode
            val nextXor = xorHex ?: cur.codecXorHex
            cur.copy(
                codecInput = nextIn,
                codecMode = nextMode,
                codecXorHex = nextXor,
                codecOutput = CodecWorkbench.inspectInput(nextIn, nextMode, nextXor)
            )
        }
    }
}
