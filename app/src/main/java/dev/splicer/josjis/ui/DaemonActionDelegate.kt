package dev.splicer.josjis.ui

import android.app.Application
import dev.splicer.josjis.domain.EngineStatus
import dev.splicer.josjis.domain.LogCategory
import dev.splicer.josjis.domain.MiniJson
import dev.splicer.josjis.domain.SplicerLogHub
import dev.splicer.josjis.nativebridge.NativeCoreGateway
import dev.splicer.josjis.overlay.SplicerOverlayService
import dev.splicer.josjis.system.LauncherAliasController
import dev.splicer.josjis.system.PrivilegeController
import dev.splicer.josjis.system.ShizukuShellClient
import dev.splicer.josjis.system.SplicerPrefsStore
import dev.splicer.josjis.system.TargetAppController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Handles daemon IPC lifecycle, 3-tier privilege probing, and overlay HUD actions.
 */
internal class DaemonActionDelegate(
    private val app: Application,
    private val gateway: NativeCoreGateway,
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<SplicerUiState>
) {
    fun handleUiPrefsAction(action: SplicerAction): Boolean {
        when (action) {
            SplicerAction.CycleThemeMode -> uiState.update { cur ->
                val next = cur.themeMode.next()
                SplicerPrefsStore.saveThemeMode(app, next)
                cur.copy(themeMode = next, bannerMessage = "Theme switched to ${next.label}", bannerIsError = false)
            }
            SplicerAction.OpenOnboardingGuide -> uiState.update { it.copy(showOnboarding = true) }
            SplicerAction.DismissOnboardingGuide -> {
                SplicerPrefsStore.setOnboardingDone(app, true)
                uiState.update { it.copy(showOnboarding = false) }
            }
            is SplicerAction.FinishOnboardingAndJump -> {
                SplicerPrefsStore.setOnboardingDone(app, true)
                uiState.update {
                    it.copy(
                        showOnboarding = false,
                        activeMainTab = action.tabIndex.coerceIn(0, 4),
                        showFrameworkPage = action.openFramework,
                        isScriptEditorOpen = false
                    )
                }
            }
            else -> return false
        }
        return true
    }

    fun refreshPrivilege(engineStatus: EngineStatus) {
        val priv = PrivilegeController.probe(app, engineStatus.suFound, engineStatus.suPath)
        uiState.update { it.copy(privilege = priv) }
    }

    fun requestShizukuPermission() {
        ShizukuShellClient.requestPermission(app) { granted, msg ->
            refreshPrivilege(uiState.value.status)
            SplicerLogHub.log(LogCategory.ENGINE, msg)
            uiState.update { it.copy(bannerMessage = msg, bannerIsError = !granted) }
        }
    }

    fun submitOverlaySample() {
        if (!gateway.isAvailable) return
        val pkg = uiState.value.selectedTarget?.packageName ?: "dev.splicer.josjis"
        SplicerOverlayService.sandboxFrameOverride = null
        scope.launch {
            val frame = withContext(Dispatchers.IO) { gateway.submitOverlaySample("HUD: $pkg", "#5B96C9") }
            uiState.update { it.copy(overlayFrame = frame, bannerMessage = "Submitted overlay frame #${frame.frameSeq}", bannerIsError = false) }
        }
    }

    fun clearOverlay() {
        SplicerOverlayService.sandboxFrameOverride = null
        if (!gateway.isAvailable) return
        scope.launch {
            val frame = withContext(Dispatchers.IO) {
                gateway.clearOverlayFrame()
                gateway.getOverlayFrame()
            }
            uiState.update { it.copy(overlayFrame = frame, bannerMessage = "Cleared OverlayFrameQueue", bannerIsError = false) }
        }
    }

    fun toggleSystemOverlay(enable: Boolean) {
        if (enable && !SplicerOverlayService.canDrawOverlays(app)) {
            SplicerOverlayService.openOverlaySettings(app)
            uiState.update {
                it.copy(
                    overlayPermissionGranted = false,
                    systemOverlayActive = false,
                    bannerMessage = "Grant 'Display over other apps' permission first",
                    bannerIsError = true
                )
            }
            return
        }
        if (enable) SplicerOverlayService.startOrUpdate(app) else SplicerOverlayService.stop(app)
        SplicerLogHub.log(LogCategory.ENGINE, if (enable) "Floating Console & HUD started" else "Floating Console & HUD stopped")
        uiState.update {
            it.copy(
                overlayPermissionGranted = SplicerOverlayService.canDrawOverlays(app),
                systemOverlayActive = enable,
                bannerMessage = if (enable) "System floating HUD started" else "System floating HUD stopped",
                bannerIsError = false
            )
        }
    }

    fun loadArmedTargets() {
        scope.launch {
            val armed = withContext(Dispatchers.IO) { TargetAppController.loadArmedPackages(app) }
            uiState.update { it.copy(armedPackages = armed) }
        }
    }

    fun toggleTargetArmed(packageName: String) {
        scope.launch {
            val (nowArmed, updatedSet) = withContext(Dispatchers.IO) {
                val pair = TargetAppController.toggleArmedPackage(app, packageName)
                if (pair.first && gateway.isAvailable && uiState.value.daemonStatus.running) {
                    gateway.sendDaemonWatch(packageName)
                }
                pair
            }
            SplicerLogHub.log(LogCategory.DAEMON, if (nowArmed) "Armed scope: $packageName" else "Disarmed: $packageName")
            uiState.update {
                it.copy(
                    armedPackages = updatedSet,
                    bannerMessage = if (nowArmed) "Armed target scope: $packageName" else "Disarmed: $packageName",
                    bannerIsError = false
                )
            }
        }
    }

    fun launchTargetApp(packageName: String) {
        val ok = TargetAppController.launchPackage(app, packageName)
        uiState.update {
            it.copy(
                bannerMessage = if (ok) "Launched $packageName" else "No launcher activity for $packageName",
                bannerIsError = !ok
            )
        }
    }

    fun openTargetAppInfo(packageName: String) {
        val ok = TargetAppController.openPackageSettings(app, packageName)
        if (!ok) {
            uiState.update { it.copy(bannerMessage = "Failed to open App Info for $packageName", bannerIsError = true) }
        }
    }

    fun forceStopTargetApp(packageName: String) {
        val st = uiState.value.status
        scope.launch {
            val (ok, msg) = withContext(Dispatchers.IO) {
                TargetAppController.forceStopPrivileged(packageName, st.suFound, st.suPath)
            }
            uiState.update { it.copy(bannerMessage = msg, bannerIsError = !ok) }
        }
    }

    fun toggleNeutralLauncher(neutral: Boolean) {
        val ok = LauncherAliasController.setNeutralEnabled(app, neutral)
        uiState.update {
            it.copy(
                neutralLauncherAlias = if (ok) neutral else it.neutralLauncherAlias,
                bannerMessage = if (ok) {
                    if (neutral) "Launcher switched to SysNotes" else "Launcher restored to Splicer"
                } else "Failed to switch launcher alias",
                bannerIsError = !ok
            )
        }
    }

    fun wipeTempAndLogs() {
        SplicerLogHub.clear()
        scope.launch {
            val removed = withContext(Dispatchers.IO) { LauncherAliasController.wipeTempFiles(app) }
            uiState.update { it.copy(bannerMessage = "Cleared logs & $removed temp file(s)", bannerIsError = false) }
        }
    }

    fun refreshDaemonLogs() {
        if (!gateway.isAvailable) return
        scope.launch {
            val lines = withContext(Dispatchers.IO) {
                val req = """{"jsonrpc":"2.0","id":7,"method":"tools/call","params":{"name":"splicer_daemon_log","arguments":{}}}"""
                val raw = gateway.dispatchLocalMcp(req)
                val parsed = MiniJson.parseObject(raw)
                val result = parsed["result"] as? Map<*, *>
                val content = (result?.get("content") as? List<*>)?.firstOrNull() as? Map<*, *>
                val text = content?.get("text") as? String ?: raw
                text.lines().filter { it.isNotBlank() }.takeLast(40)
            }
            uiState.update { it.copy(daemonLogs = lines, bannerMessage = "Refreshed ${lines.size} daemon log line(s)", bannerIsError = false) }
        }
    }
}
