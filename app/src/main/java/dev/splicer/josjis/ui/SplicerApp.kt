package dev.splicer.josjis.ui

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import dev.splicer.josjis.overlay.SplicerOverlayService
import dev.splicer.josjis.ui.components.OnboardingGuideDialog
import dev.splicer.josjis.ui.components.SplicerCapsuleNavBar
import dev.splicer.josjis.ui.components.SplicerDestinations
import dev.splicer.josjis.ui.components.SplicerHostCallbacks
import dev.splicer.josjis.ui.components.SplicerNavRail
import dev.splicer.josjis.ui.components.SplicerTopBar
import dev.splicer.josjis.ui.screens.BinaryLabScreen
import dev.splicer.josjis.ui.screens.CoreEngineScreen
import dev.splicer.josjis.ui.screens.HookLabScreen
import dev.splicer.josjis.ui.screens.McpSecurityScreen
import dev.splicer.josjis.ui.screens.TargetsScreen
import dev.splicer.josjis.ui.theme.SplicerColors

@Composable
fun SplicerApp(
    viewModel: SplicerViewModel,
    callbacks: SplicerHostCallbacks = SplicerHostCallbacks()
) {
    val state by viewModel.uiState.collectAsState()
    val dispatch: (SplicerAction) -> Unit = viewModel::onAction
    val pal = SplicerColors
    val snackbarHostState = remember { SnackbarHostState() }
    val useRail = LocalConfiguration.current.screenWidthDp >= 600
    val activeDest = SplicerDestinations.getOrElse(state.activeMainTab) { SplicerDestinations[0] }
    val hideOuterTopBar = (state.activeMainTab == 0 && state.showFrameworkPage) ||
        (state.activeMainTab == 2 && state.isScriptEditorOpen)

    LaunchedEffect(state.bannerMessage) {
        if (state.bannerMessage.isNotEmpty()) {
            snackbarHostState.showSnackbar(
                message = state.bannerMessage,
                duration = SnackbarDuration.Short
            )
            dispatch(SplicerAction.DismissBanner)
        }
    }

    LaunchedEffect(state.pendingExportFileName) {
        if (state.pendingExportFileName.isNotEmpty()) {
            callbacks.onSaveJsToStorage(state.pendingExportFileName)
        }
    }

    LaunchedEffect(state.pendingFrameworkImportKind) {
        if (state.pendingFrameworkImportKind.isNotEmpty()) {
            callbacks.onPickFrameworkArchive()
        }
    }

    LaunchedEffect(state.armedPackages, state.scriptBindings) {
        val pkgs = (state.armedPackages + state.scriptBindings.packageScripts.keys).distinct().sorted()
        SplicerOverlayService.activeScopeSummaries = pkgs.map { pkg ->
            val ids = state.scriptBindings.effectiveScriptIds(pkg)
            pkg to if (ids.isEmpty()) "armed · no .js bound" else "${ids.size} .js: ${ids.joinToString(", ") { "$it.js" }}"
        }
    }

    if (state.showOnboarding) {
        OnboardingGuideDialog(
            abi = state.status.abi,
            suFound = state.status.suFound,
            shizukuReady = state.privilege.shizukuPermissionGranted || state.privilege.shizukuBinderAlive,
            onSkipOrDone = { dispatch(SplicerAction.DismissOnboardingGuide) },
            onJumpToFeature = { tab, fw -> dispatch(SplicerAction.FinishOnboardingAndJump(tab, fw)) }
        )
    }

    Scaffold(
        containerColor = pal.chassis,
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = pal.elevated,
                    contentColor = if (state.bannerIsError) pal.crimson else pal.cyan
                )
            }
        },
        topBar = {
            if (!hideOuterTopBar) {
                SplicerTopBar(state = state, sectionLabel = activeDest.label, onAction = dispatch)
            }
        },
        bottomBar = {
            if (!useRail) {
                SplicerCapsuleNavBar(
                    selectedIndex = state.activeMainTab,
                    onSelect = { dispatch(SplicerAction.SelectMainTab(it)) }
                )
            }
        }
    ) { innerPadding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .background(pal.chassis)
                .padding(innerPadding)
                .imePadding()
        ) {
            if (useRail) {
                SplicerNavRail(
                    selectedIndex = state.activeMainTab,
                    onSelect = { dispatch(SplicerAction.SelectMainTab(it)) }
                )
            }

            Crossfade(
                targetState = state.activeMainTab,
                label = "main_tab",
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) { tab ->
                when (tab) {
                    0 -> CoreEngineScreen(state = state, onAction = dispatch, callbacks = callbacks)
                    1 -> TargetsScreen(state = state, onAction = dispatch, callbacks = callbacks)
                    2 -> HookLabScreen(state = state, onAction = dispatch, callbacks = callbacks)
                    3 -> BinaryLabScreen(state = state, onAction = dispatch, callbacks = callbacks)
                    else -> McpSecurityScreen(state = state, onAction = dispatch)
                }
            }
        }
    }
}
