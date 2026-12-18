package dev.splicer.josjis.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.splicer.josjis.domain.FrameworkItemState
import dev.splicer.josjis.domain.FrameworkKind
import dev.splicer.josjis.domain.GadgetMode
import dev.splicer.josjis.ui.SplicerAction
import dev.splicer.josjis.ui.SplicerUiState
import dev.splicer.josjis.ui.components.AdaptiveActionRow
import dev.splicer.josjis.ui.components.CodeSurface
import dev.splicer.josjis.ui.components.SectionCard
import dev.splicer.josjis.ui.components.SplicerDangerButton
import dev.splicer.josjis.ui.components.SplicerOutlineButton
import dev.splicer.josjis.ui.components.SplicerPrimaryButton
import dev.splicer.josjis.ui.components.StatusChip
import dev.splicer.josjis.ui.theme.SplicerColors

@Composable
fun FrameworkManagerPanel(
    state: SplicerUiState,
    onAction: (SplicerAction) -> Unit
) {
    val pal = SplicerColors
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(title = "Runtime Framework Manager") {
            Text(
                text = "Download, unpack (.xz/.gz/.zip/ELF), verify, and enable FridaMod, FridaServer, FridaInject, or non-root FridaGadget for multi-.js sessions. Binaries store under neutral names in filesDir/ws_rt/.",
                style = MaterialTheme.typography.bodyMedium,
                color = pal.textMuted
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StatusChip(text = "ABI: ${state.status.abi}", color = pal.cyan)
                val privChip = when {
                    state.status.suFound -> "ROOT SU READY" to pal.green
                    state.privilege.canExecRoot -> "SHIZUKU ROOT (UID 0)" to pal.green
                    state.privilege.canExecShell -> "SHIZUKU (UID 2000)" to pal.cyan
                    else -> "NON-ROOT (GADGET / ADB)" to pal.amber
                }
                StatusChip(text = privChip.first, color = privChip.second)
            }
        }

        state.frameworks.forEach { item ->
            FrameworkCard(
                item = item,
                canExecShell = state.privilege.canExecShell,
                execLabel = state.privilege.execLabel,
                onAction = onAction
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FrameworkCard(
    item: FrameworkItemState,
    canExecShell: Boolean,
    execLabel: String,
    onAction: (SplicerAction) -> Unit
) {
    val pal = SplicerColors
    val clipboard = LocalClipboardManager.current
    var showAdvanced by rememberSaveable(item.kind.id) { mutableStateOf(false) }

    SectionCard(title = item.kind.title) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    StatusChip(text = item.kind.badge, color = pal.cyan)
                    if (item.installed) {
                        val ver = item.installedVersion.ifBlank { "ready" }
                        StatusChip(text = "Installed ($ver)", color = pal.green)
                    } else {
                        StatusChip(text = "Not installed", color = pal.textMuted)
                    }
                    if (item.running && item.pid > 0) {
                        StatusChip(text = "PID ${item.pid}", color = pal.green)
                    }
                }
                Text(
                    text = item.kind.description,
                    fontSize = 12.sp,
                    color = pal.textMuted
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Switch(
                    checked = item.enabled,
                    enabled = item.installed && !item.busy,
                    onCheckedChange = { onAction(SplicerAction.ToggleFrameworkEnabled(item.kind, it)) }
                )
                Text(
                    text = if (item.enabled) "Active" else "Enable",
                    fontSize = 11.sp,
                    color = if (item.enabled) pal.green else pal.textMuted
                )
            }
        }

        if (item.installed && item.elfArchLabel.isNotBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            val mb = "%.1f".format(item.binarySizeBytes / (1024f * 1024f))
            Text(
                text = "Binary: ${item.kind.stealthFileName} · ${item.elfArchLabel} · $mb MB",
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = pal.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (item.busy) {
            Spacer(modifier = Modifier.height(8.dp))
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = pal.cyan)
            if (item.progressText.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(item.progressText, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = pal.cyan)
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = if (showAdvanced) "▾ Hide Source URL / Version / Port" else "▸ Version (${item.targetVersionInput}), Custom URL & Port (${item.listenPort})",
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = pal.cyan,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .clickable { showAdvanced = !showAdvanced }
                .padding(vertical = 4.dp)
        )

        if (showAdvanced) {
            Spacer(modifier = Modifier.height(6.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(pal.codeBg)
                    .border(1.dp, pal.border, RoundedCornerShape(10.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = item.targetVersionInput,
                        onValueChange = { onAction(SplicerAction.UpdateFrameworkVersion(item.kind, it)) },
                        label = { Text("Tag / 'latest'") },
                        singleLine = true,
                        modifier = Modifier.weight(1.2f)
                    )
                    OutlinedTextField(
                        value = item.listenPort.toString(),
                        onValueChange = { txt -> txt.toIntOrNull()?.let { onAction(SplicerAction.UpdateFrameworkPort(item.kind, it)) } },
                        label = { Text("Port") },
                        singleLine = true,
                        modifier = Modifier.weight(0.8f)
                    )
                }
                OutlinedTextField(
                    value = item.customUrl,
                    onValueChange = { onAction(SplicerAction.UpdateFrameworkCustomUrl(item.kind, it)) },
                    label = { Text("Direct URL or GitHub Fork (.xz / .gz / .zip / ELF)") },
                    singleLine = true,
                    trailingIcon = {
                        TextButton(onClick = {
                            clipboard.getText()?.text?.trim()?.takeIf { it.isNotEmpty() }?.let {
                                onAction(SplicerAction.UpdateFrameworkCustomUrl(item.kind, it))
                            }
                        }) { Text("Paste", fontSize = 12.sp, color = pal.cyan) }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                if (item.kind.isSharedLib) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        GadgetMode.entries.forEach { m ->
                            FilterChip(
                                selected = item.gadgetMode == m,
                                onClick = { onAction(SplicerAction.SelectGadgetMode(item.kind, m)) },
                                label = { Text(m.label, maxLines = 1) }
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        AdaptiveActionRow(
            first = { mod ->
                SplicerPrimaryButton(
                    text = if (item.installed) "Update" else "Install",
                    icon = Icons.Rounded.Download,
                    enabled = !item.busy,
                    onClick = { onAction(SplicerAction.DownloadFramework(item.kind)) },
                    modifier = mod
                )
            },
            second = { mod ->
                SplicerOutlineButton(
                    text = "Import File",
                    icon = Icons.Rounded.FolderOpen,
                    accent = pal.cyan,
                    enabled = !item.busy,
                    onClick = { onAction(SplicerAction.RequestImportFramework(item.kind)) },
                    modifier = mod
                )
            }
        )

        if (item.installed) {
            Spacer(modifier = Modifier.height(8.dp))
            AdaptiveActionRow(
                first = { mod ->
                    if (item.kind.isSharedLib) {
                        SplicerOutlineButton(
                            text = "Export Gadget Bundle",
                            icon = Icons.Rounded.IosShare,
                            accent = pal.green,
                            onClick = { onAction(SplicerAction.ExportGadgetConfig(item.kind)) },
                            modifier = mod
                        )
                    } else if (item.kind == FrameworkKind.FRIDA_INJECT) {
                        val cli = "/data/local/tmp/${item.kind.stealthFileName} -f <package> -s /data/local/tmp/bundle.js"
                        SplicerOutlineButton(
                            text = "Copy Inject CLI",
                            icon = Icons.Rounded.ContentCopy,
                            accent = pal.cyan,
                            onClick = { clipboard.setText(AnnotatedString(cli)) },
                            modifier = mod
                        )
                    } else if (item.running) {
                        SplicerOutlineButton(
                            text = "Stop Server",
                            icon = Icons.Rounded.Stop,
                            accent = pal.amber,
                            onClick = { onAction(SplicerAction.StopFrameworkServer(item.kind)) },
                            modifier = mod
                        )
                    } else {
                        SplicerOutlineButton(
                            text = if (canExecShell) "Start Server ($execLabel)" else "ADB Cmd",
                            icon = Icons.Rounded.PlayArrow,
                            accent = pal.green,
                            onClick = { onAction(SplicerAction.StartFrameworkServer(item.kind)) },
                            modifier = mod
                        )
                    }
                },
                second = { mod ->
                    SplicerDangerButton(
                        text = "Delete",
                        icon = Icons.Rounded.DeleteOutline,
                        enabled = !item.busy,
                        onClick = { onAction(SplicerAction.DeleteFramework(item.kind)) },
                        modifier = mod
                    )
                }
            )
        }

        if (item.lastStatus.isNotBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            CodeSurface(scrollable = false) {
                Text(
                    text = item.lastStatus,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = pal.textPrimary,
                    modifier = Modifier.clickable { clipboard.setText(AnnotatedString(item.lastStatus)) }
                )
            }
        }
    }
}
