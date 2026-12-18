package dev.splicer.josjis.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.splicer.josjis.domain.ElfModuleInfo
import dev.splicer.josjis.ui.SplicerAction
import dev.splicer.josjis.ui.SplicerUiState
import dev.splicer.josjis.ui.components.CodeSurface
import dev.splicer.josjis.ui.components.OverlayHudPreview
import dev.splicer.josjis.ui.components.SectionCard
import dev.splicer.josjis.ui.components.SplicerOutlineButton
import dev.splicer.josjis.ui.components.StatusChip
import dev.splicer.josjis.ui.theme.SplicerColors

@Composable
fun CoreBusAndHudPanel(
    state: SplicerUiState,
    onAction: (SplicerAction) -> Unit
) {
    val pal = SplicerColors
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(title = "Unified Hook Bus (${state.hookBus.activeCount} active)") {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SplicerOutlineButton(
                    text = "Attach Demo",
                    onClick = { onAction(SplicerAction.AttachDemoHookBus) },
                    accent = pal.cyan,
                    modifier = Modifier.weight(1f)
                )
                SplicerOutlineButton(
                    text = "Detach All",
                    onClick = { onAction(SplicerAction.ClearHookBus) },
                    accent = pal.amber,
                    modifier = Modifier.weight(1f)
                )
            }
            if (state.hookBus.nodes.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                CodeSurface(scrollable = true) {
                    Text(
                        text = state.hookBus.nodes.joinToString("\n") { n ->
                            "#${n.id} [${n.state}] p=${n.priority} ${n.target} <- ${n.module}"
                        },
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = pal.cyan
                    )
                }
            }
        }

        SectionCard(title = "Diagnostic Overlay HUD") {
            OverlayHudPreview(frame = state.overlayFrame)
            Spacer(modifier = Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SplicerOutlineButton(
                    text = "Push HUD",
                    onClick = { onAction(SplicerAction.SubmitOverlaySample) },
                    accent = pal.cyan,
                    modifier = Modifier.weight(1f)
                )
                SplicerOutlineButton(
                    text = "Clear HUD",
                    onClick = { onAction(SplicerAction.ClearOverlay) },
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = "System Floating Window",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (state.overlayPermissionGranted) "TYPE_APPLICATION_OVERLAY ready" else "Needs 'Display over other apps'",
                        style = MaterialTheme.typography.labelMedium,
                        color = pal.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (state.overlayPermissionGranted) {
                    Switch(
                        checked = state.systemOverlayActive,
                        onCheckedChange = { onAction(SplicerAction.ToggleSystemOverlay(it)) }
                    )
                } else {
                    SplicerOutlineButton(
                        text = "Grant",
                        onClick = { onAction(SplicerAction.RequestOverlayPermission) },
                        accent = pal.amber
                    )
                }
            }
        }
    }
}

@Composable
fun CoreMapFilterBar(
    query: String,
    onQueryChange: (String) -> Unit
) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        label = { Text("Filter /proc/self/maps") },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Rounded.Close, contentDescription = "Clear")
                }
            }
        },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
fun CoreMapModuleCard(
    mod: ElfModuleInfo,
    onClick: () -> Unit
) {
    val pal = SplicerColors
    Card(
        colors = CardDefaults.cardColors(containerColor = pal.surface),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, pal.border, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(mod.shortName, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    text = "${mod.base} · ${mod.size / 1024} KiB · ${mod.segments} segs",
                    style = MaterialTheme.typography.labelMedium,
                    color = pal.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StatusChip(text = if (mod.validElf) "ELF${mod.elfBits}" else "MAP", color = if (mod.validElf) pal.cyan else pal.textMuted)
                Icon(Icons.Rounded.ChevronRight, contentDescription = "Dissect", tint = pal.textMuted)
            }
        }
    }
}
