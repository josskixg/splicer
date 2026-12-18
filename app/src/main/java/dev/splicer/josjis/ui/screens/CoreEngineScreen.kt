package dev.splicer.josjis.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.splicer.josjis.domain.FrameworkKind
import dev.splicer.josjis.ui.SplicerAction
import dev.splicer.josjis.ui.SplicerUiState
import dev.splicer.josjis.ui.components.FlatDivider
import dev.splicer.josjis.ui.components.KeyValueRow
import dev.splicer.josjis.ui.components.SectionLabel
import dev.splicer.josjis.ui.components.SplicerHostCallbacks
import dev.splicer.josjis.ui.components.StatusChip
import dev.splicer.josjis.ui.theme.SplicerColors

/**
 * Calm native Material 3 Home tab: single hero status card + flat control & device lists.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CoreEngineScreen(
    state: SplicerUiState,
    onAction: (SplicerAction) -> Unit,
    @Suppress("UNUSED_PARAMETER") callbacks: SplicerHostCallbacks = SplicerHostCallbacks()
) {
    val pal = SplicerColors
    var showUrlDialog by rememberSaveable { mutableStateOf(false) }

    BackHandler(enabled = state.showFrameworkPage) {
        onAction(SplicerAction.CloseFrameworkPage)
    }

    if (showUrlDialog) {
        FrameworkUrlInstallDialog(
            onDismiss = { showUrlDialog = false },
            onInstall = { kind, url ->
                showUrlDialog = false
                onAction(SplicerAction.InstallFrameworkFromUrl(kind, url))
            }
        )
    }

    if (state.showFrameworkPage) {
        val installedCount = state.frameworks.count { it.installed }
        Column(modifier = Modifier.fillMaxSize()) {
            TopAppBar(
                windowInsets = WindowInsets(0, 0, 0, 0),
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = pal.chassis,
                    titleContentColor = pal.textPrimary
                ),
                navigationIcon = {
                    IconButton(onClick = { onAction(SplicerAction.CloseFrameworkPage) }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = pal.textPrimary)
                    }
                },
                title = {
                    Text(
                        text = "Framework Runtime",
                        fontSize = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = pal.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                actions = {
                    StatusChip(
                        text = "$installedCount/${state.frameworks.size}",
                        color = if (installedCount > 0) pal.green else pal.textMuted
                    )
                    IconButton(onClick = { showUrlDialog = true }) {
                        Icon(Icons.Rounded.Link, contentDescription = "Install from URL", tint = pal.cyan)
                    }
                }
            )
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                contentPadding = PaddingValues(top = 6.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item { FrameworkManagerPanel(state = state, onAction = onAction) }
            }
        }
        return
    }

    val runningFw = state.frameworks.firstOrNull { it.running }
    val enabledFw = state.frameworks.firstOrNull { it.enabled && it.installed }
    val activeFw = runningFw ?: enabledFw
    val gadgetReady = state.frameworks.any { it.kind == FrameworkKind.FRIDA_GADGET && it.installed && it.enabled }

    val (modeTitle, modeAccent) = when {
        runningFw != null -> "Running · ${runningFw.kind.title}" to pal.green
        state.status.suFound -> "Root Ready" to pal.green
        state.privilege.canExecRoot -> "Shizuku Root Ready" to pal.green
        state.privilege.shizukuPermissionGranted -> "Shizuku Ready" to pal.cyan
        gadgetReady -> "Gadget Ready" to pal.amber
        else -> "Local Sandbox" to pal.textMuted
    }
    val modeSubtitle = buildString {
        append(if (activeFw != null) "${activeFw.kind.title} :${activeFw.listenPort}" else "No framework active")
        append(" · ")
        append(state.status.abi.ifBlank { "arm64-v8a" })
        if (runningFw != null && runningFw.pid > 0) append(" · PID ${runningFw.pid}")
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp)
    ) {
        item {
            Surface(
                color = pal.surface,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 18.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(modeAccent)
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(
                            text = modeTitle,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = pal.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = modeSubtitle,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            color = pal.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    when {
                        enabledFw != null && !enabledFw.kind.isSharedLib && !enabledFw.running && state.privilege.canExecShell ->
                            FilledTonalButton(onClick = { onAction(SplicerAction.StartFrameworkServer(enabledFw.kind)) }) {
                                Text("Start")
                            }
                        runningFw != null ->
                            FilledTonalButton(onClick = { onAction(SplicerAction.StopFrameworkServer(runningFw.kind)) }) {
                                Text("Stop")
                            }
                        else ->
                            FilledTonalButton(onClick = { onAction(SplicerAction.OpenFrameworkTab) }) {
                                Text("Setup")
                            }
                    }
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
        }

        item {
            SectionLabel("Runtime & Controls")
            FlatNavRow(
                title = "Framework Manager",
                subtitle = "${state.frameworks.count { it.installed }} installed · ${activeFw?.kind?.title ?: "None selected"}",
                onClick = { onAction(SplicerAction.OpenFrameworkTab) }
            )
            FlatDivider()
            if (state.privilege.shizukuInstalled && !state.privilege.shizukuPermissionGranted) {
                FlatNavRow(
                    title = "Shizuku Access",
                    subtitle = if (state.privilege.shizukuBinderAlive) {
                        "Binder alive · tap to authorize Shizuku / Shizuku-Next"
                    } else {
                        "Installed (${state.privilege.shizukuVersion.ifBlank { "Next" }}) · tap to connect"
                    },
                    onClick = callbacks.onRequestShizukuPermission
                )
                FlatDivider()
            }
            FlatSwitchRow(
                title = "Floating Window",
                subtitle = if (state.overlayPermissionGranted) {
                    if (state.systemOverlayActive) "Overlay live" else "Overlay off"
                } else "Tap to grant overlay permission",
                checked = state.systemOverlayActive,
                onCheckedChange = {
                    if (!state.overlayPermissionGranted && it) onAction(SplicerAction.RequestOverlayPermission)
                    else onAction(SplicerAction.ToggleSystemOverlay(it))
                }
            )
            FlatDivider()
            FlatSwitchRow(
                title = "Loopback MCP Server",
                subtitle = if (state.mcpState.running) "127.0.0.1:${state.mcpPort} active" else "127.0.0.1:${state.mcpPort} idle",
                checked = state.mcpState.running,
                onCheckedChange = { onAction(SplicerAction.ToggleMcpServer(it)) }
            )
            FlatDivider()
            Spacer(modifier = Modifier.height(14.dp))
        }

        item {
            SectionLabel("Workspace")
            KeyValueRow("Armed Apps", "${state.armedPackages.size} target(s)")
            KeyValueRow("Saved Scripts", "${state.savedScripts.size} file(s) · ${state.scriptBindings.globalScripts.size} global")
            Spacer(modifier = Modifier.height(14.dp))
        }

        item {
            SectionLabel("Device")
            KeyValueRow("ABI / Page", "${state.status.abi.ifBlank { "-" }} · ${state.status.pageSize} B")
            KeyValueRow("Privilege", state.privilege.activeTier.title)
            KeyValueRow("Root / Kernel", "su=${state.status.suFound} · kmod=${state.status.kernelNodeFound}")
            state.deviceInfo.take(4).forEach { (k, v) -> KeyValueRow(k, v) }
        }
    }
}

@Composable
private fun FlatNavRow(title: String, subtitle: String, onClick: () -> Unit) {
    val pal = SplicerColors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp)
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = pal.textPrimary)
            Text(subtitle, style = MaterialTheme.typography.labelMedium, color = pal.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = pal.textMuted)
    }
}

@Composable
private fun FlatSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val pal = SplicerColors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 10.dp)
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = pal.textPrimary)
            Text(subtitle, style = MaterialTheme.typography.labelMedium, color = pal.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
