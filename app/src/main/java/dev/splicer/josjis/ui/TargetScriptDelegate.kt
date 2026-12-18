package dev.splicer.josjis.ui

import android.app.Application
import dev.splicer.josjis.domain.FrameworkKind
import dev.splicer.josjis.domain.HookLabCoordinator
import dev.splicer.josjis.domain.LogCategory
import dev.splicer.josjis.domain.OverlayFrameState
import dev.splicer.josjis.domain.SplicerLogHub
import dev.splicer.josjis.overlay.SplicerOverlayService
import dev.splicer.josjis.system.OnDeviceInjector
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Handles Per-APK Multi-`.js` bindings, multi-script Sandbox/Bundle runs,
 * and on-device `FridaInject` execution.
 */
internal class TargetScriptDelegate(
    private val app: Application,
    private val hookLab: HookLabCoordinator,
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<SplicerUiState>
) {
    fun syncOverlaySummaries() {
        val st = uiState.value
        val snap = st.scriptBindings
        val pkgs = (st.armedPackages + snap.packageScripts.keys).distinct().sorted()
        SplicerOverlayService.activeScopeSummaries = pkgs.map { pkg ->
            val ids = snap.effectiveScriptIds(pkg)
            pkg to if (ids.isEmpty()) "armed · no .js bound" else "${ids.size} .js: ${ids.joinToString(", ") { "$it.js" }}"
        }
    }

    fun handle(action: SplicerAction): Boolean {
        when (action) {
            is SplicerAction.ToggleAppScriptBinding -> toggleAppScript(action.packageName, action.scriptId)
            is SplicerAction.MoveAppScriptOrder -> moveAppScript(action.packageName, action.scriptId, action.delta)
            is SplicerAction.ToggleGlobalScriptBinding -> toggleGlobalScript(action.scriptId)
            is SplicerAction.RunTargetMultiScriptsInSandbox -> runMultiScriptsForPackage(action.packageName)
            is SplicerAction.ExportTargetMultiBundle -> exportMultiBundleForPackage(action.packageName)
            is SplicerAction.InjectTargetOnDevice -> injectTargetOnDevice(action.packageName)
            SplicerAction.StopOnDeviceInjection -> stopOnDeviceInjection()
            else -> return false
        }
        return true
    }

    private fun toggleAppScript(packageName: String, scriptId: String) {
        scope.launch {
            val snap = withContext(Dispatchers.IO) { hookLab.bindingStore.togglePackageScript(packageName, scriptId) }
            uiState.update { it.copy(scriptBindings = snap) }
            syncOverlaySummaries()
            val bound = scriptId in snap.directScriptsForPackage(packageName)
            SplicerLogHub.log(LogCategory.SCRIPT, if (bound) "Bound '$scriptId.js' -> $packageName" else "Unbound '$scriptId.js' from $packageName")
        }
    }

    private fun moveAppScript(packageName: String, scriptId: String, delta: Int) {
        scope.launch {
            val snap = withContext(Dispatchers.IO) { hookLab.bindingStore.movePackageScript(packageName, scriptId, delta) }
            uiState.update { it.copy(scriptBindings = snap) }
            syncOverlaySummaries()
        }
    }

    private fun toggleGlobalScript(scriptId: String) {
        scope.launch {
            val snap = withContext(Dispatchers.IO) { hookLab.bindingStore.toggleGlobalScript(scriptId) }
            uiState.update { it.copy(scriptBindings = snap) }
            syncOverlaySummaries()
            val isGlob = scriptId in snap.globalScripts
            SplicerLogHub.log(LogCategory.SCRIPT, if (isGlob) "Global hook enabled: $scriptId.js" else "Global hook disabled: $scriptId.js")
        }
    }

    private fun runMultiScriptsForPackage(packageName: String) {
        val st = uiState.value
        val resolved = hookLab.bindingStore.resolveScriptsForPackage(packageName, st.savedScripts)
        if (resolved.isEmpty()) {
            uiState.update { it.copy(bannerMessage = "No .js scripts bound to $packageName", bannerIsError = true) }
            return
        }
        val abi = st.status.abi.replace("\"", "")
        val ctx = """{"packageName":"${packageName.replace("\"", "")}","pid":${st.status.pid},"uid":${st.status.uid},"abi":"$abi"}"""
        scope.launch(Dispatchers.IO) {
            val res = hookLab.runMultiInSandbox(resolved, ctx)
            val hudFrame = if (res.ok) {
                OverlayFrameState.fromJson("""{"frameSeq":${System.currentTimeMillis() % 10000},"primitives":${res.drawPrimitivesJson}}""")
                    .takeIf { it.primitives.isNotEmpty() }
            } else null
            hudFrame?.let { SplicerOverlayService.sandboxFrameOverride = it }
            SplicerLogHub.log(LogCategory.SCRIPT, "[$packageName] Ran ${resolved.size} .js -> ok=${res.ok}, bus=${res.busNodesCount}")
            SplicerLogHub.logLines(LogCategory.SCRIPT, res.logs)
            uiState.update {
                it.copy(
                    lastSandboxResult = res,
                    overlayFrame = hudFrame ?: it.overlayFrame,
                    activeMainTab = 2,
                    isScriptEditorOpen = true,
                    targetForensics = null,
                    bannerMessage = if (res.ok) "Executed ${resolved.size} .js for $packageName (bus=${res.busNodesCount})" else res.error,
                    bannerIsError = !res.ok
                )
            }
        }
    }

    private fun exportMultiBundleForPackage(packageName: String) {
        val st = uiState.value
        val resolved = hookLab.bindingStore.resolveScriptsForPackage(packageName, st.savedScripts)
        if (resolved.isEmpty()) {
            uiState.update { it.copy(bannerMessage = "Bind at least 1 .js script first", bannerIsError = true) }
            return
        }
        scope.launch {
            val (ok, msg) = withContext(Dispatchers.IO) { hookLab.exportPackageMultiBundle(packageName, resolved) }
            SplicerLogHub.log(LogCategory.SCRIPT, if (ok) "Exported $packageName (${resolved.size} .js) -> $msg" else msg)
            uiState.update {
                it.copy(
                    lastExportedBundlePath = if (ok) msg else it.lastExportedBundlePath,
                    bannerMessage = if (ok) "Packaged ${resolved.size} .js for $packageName -> $msg" else msg,
                    bannerIsError = !ok
                )
            }
        }
    }

    private fun injectTargetOnDevice(packageName: String) {
        val st = uiState.value
        val injectBin = File(app.filesDir, "ws_rt/${FrameworkKind.FRIDA_INJECT.stealthFileName}")
        if (!injectBin.exists()) {
            uiState.update { it.copy(bannerMessage = "Install FridaInject in Framework Manager first", bannerIsError = true) }
            return
        }
        val resolved = hookLab.bindingStore.resolveScriptsForPackage(packageName, st.savedScripts)
        if (resolved.isEmpty()) {
            uiState.update { it.copy(bannerMessage = "Bind at least 1 .js script to $packageName first", bannerIsError = true) }
            return
        }
        scope.launch {
            val (ok, msg) = withContext(Dispatchers.IO) { hookLab.exportPackageMultiBundle(packageName, resolved) }
            if (!ok) {
                uiState.update { it.copy(bannerMessage = msg, bannerIsError = true) }
                return@launch
            }
            val bundleFile = File(msg)
            val canInject = st.privilege.canExecRoot || st.privilege.canExecShell
            if (!canInject) {
                val cmd = OnDeviceInjector.buildAdbInjectCommand(injectBin.absolutePath, bundleFile.absolutePath, packageName)
                SplicerLogHub.log(LogCategory.DAEMON, "Non-root ADB inject CLI:\n$cmd")
                uiState.update {
                    it.copy(
                        lastExportedBundlePath = msg,
                        bannerMessage = "Root & Shizuku unavailable: ADB inject command logged to System Logs",
                        bannerIsError = false
                    )
                }
                return@launch
            }
            val started = withContext(Dispatchers.IO) {
                OnDeviceInjector.startPrivilegedInjection(
                    injectBin = injectBin,
                    bundleFile = bundleFile,
                    packageName = packageName,
                    suFound = st.status.suFound,
                    suPath = st.status.suPath,
                    onLogLine = { line -> SplicerLogHub.log(LogCategory.SCRIPT, "[$packageName] $line") },
                    onExit = { code ->
                        SplicerLogHub.log(LogCategory.DAEMON, "FridaInject exited ($code) for $packageName")
                        uiState.update { cur -> if (cur.activeInjectPackage == packageName) cur.copy(activeInjectPackage = "") else cur }
                    }
                )
            }
            started.fold(
                onSuccess = {
                    val via = st.privilege.execLabel
                    SplicerLogHub.log(LogCategory.DAEMON, "Injecting ${resolved.size} .js -> $packageName via $via")
                    uiState.update {
                        it.copy(
                            activeInjectPackage = packageName,
                            lastExportedBundlePath = msg,
                            bannerMessage = "Live inject running for $packageName (${resolved.size} .js · $via)",
                            bannerIsError = false
                        )
                    }
                },
                onFailure = { err ->
                    uiState.update { it.copy(bannerMessage = "Inject failed: ${err.message ?: "privilege error"}", bannerIsError = true) }
                }
            )
        }
    }

    private fun stopOnDeviceInjection() {
        val st = uiState.value
        scope.launch(Dispatchers.IO) {
            OnDeviceInjector.stopInjection(st.privilege.canExecShell, st.status.suFound, st.status.suPath)
        }
        uiState.update { it.copy(activeInjectPackage = "", bannerMessage = "Stopped live on-device injection", bannerIsError = false) }
    }
}
