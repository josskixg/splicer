package dev.splicer.josjis.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.splicer.josjis.ui.SplicerAction
import dev.splicer.josjis.ui.SplicerUiState
import dev.splicer.josjis.ui.components.AdaptiveActionRow
import dev.splicer.josjis.ui.components.CodeSurface
import dev.splicer.josjis.ui.components.CompactActionChip
import dev.splicer.josjis.ui.components.KeyValueRow
import dev.splicer.josjis.ui.components.SectionCard
import dev.splicer.josjis.ui.components.SegmentedTabStrip
import dev.splicer.josjis.ui.components.SplicerHostCallbacks
import dev.splicer.josjis.ui.components.SplicerOutlineButton
import dev.splicer.josjis.ui.components.SplicerPrimaryButton
import dev.splicer.josjis.ui.components.TelemetryStrip
import dev.splicer.josjis.ui.theme.SplicerColors

/**
 * Tools tab: full-width M3 sub-tabs for ELF64/32 Dissector, Symbols, Strings, Hex/Codec, and Engine/HUD.
 */
@Composable
fun BinaryLabScreen(
    state: SplicerUiState,
    onAction: (SplicerAction) -> Unit,
    callbacks: SplicerHostCallbacks = SplicerHostCallbacks()
) {
    val pal = SplicerColors
    var subTab by rememberSaveable { mutableIntStateOf(0) }
    var mapFilter by rememberSaveable { mutableStateOf("") }
    val elf = state.elfReport

    val qMap = mapFilter.trim().lowercase()
    val filteredMaps = state.modules.filter {
        qMap.isEmpty() || it.path.lowercase().contains(qMap) || it.shortName.lowercase().contains(qMap)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        SegmentedTabStrip(
            tabs = listOf("ELF Info", "Symbols", "Strings", "Hex/Codec", "Engine & HUD"),
            selectedIndex = subTab,
            onSelect = { subTab = it }
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                TelemetryStrip(
                    items = listOf(
                        Triple("ARCH", elf?.arch ?: state.status.abi.ifBlank { "-" }, pal.cyan),
                        Triple("EXPORTS", "${elf?.exportCount ?: 0}", pal.green),
                        Triple("IMPORTS", "${elf?.importCount ?: 0}", pal.textPrimary),
                        Triple("SPLICES", "${state.status.activeSplices}", pal.amber)
                    )
                )
            }

            item {
                SectionCard(title = state.activeElfLabel.ifBlank { "ELF Dissector & Binary Tools" }) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = state.activeElfPath.ifBlank { "Tap any .so in Apps or open a local ELF file" },
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = pal.textMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        )
                        CompactActionChip("Open ELF", pal.cyan, callbacks.onPickElfBinary)
                    }
                }
            }

            when (subTab) {
                0 -> item { ElfHeaderAndAobPanel(state = state, onAction = onAction) }
                1 -> item { ElfSymbolsPanel(state = state, onAction = onAction) }
                2 -> item { ElfStringsPanel(state = state, onAction = onAction) }
                3 -> item { HexCodecPanel(state = state, onAction = onAction) }
                else -> {
                    item {
                        SectionCard(title = "Self-Splice PoC & Live AOB Arena") {
                            AdaptiveActionRow(
                                first = { mod ->
                                    SplicerPrimaryButton("Execute Self-Splice", { onAction(SplicerAction.ExecuteSelfSplice) }, modifier = mod)
                                },
                                second = { mod ->
                                    SplicerOutlineButton("Refresh Telemetry", { onAction(SplicerAction.RefreshTelemetry) }, modifier = mod)
                                }
                            )
                            state.lastSpliceResult?.let { res ->
                                Spacer(modifier = Modifier.height(8.dp))
                                KeyValueRow("Transition", "${res.baselineValue} -> ${res.splicedValue} -> ${res.restoredValue}")
                                KeyValueRow("Elapsed", "${res.elapsedUs} us")
                                Text(res.detail, style = MaterialTheme.typography.labelMedium, color = if (res.ok) pal.green else pal.crimson)
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = state.aobQuery,
                                    onValueChange = { onAction(SplicerAction.UpdateAobQuery(it)) },
                                    label = { Text("In-process AOB query") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                SplicerOutlineButton("Scan", { onAction(SplicerAction.RunAobScan) }, accent = pal.cyan)
                            }
                            state.lastAobResult?.let { res ->
                                Spacer(modifier = Modifier.height(8.dp))
                                CodeSurface(scrollable = true) {
                                    Text(
                                        text = if (res.ok) "${res.hitCount} hit(s) across ${res.arenaBytes / 1024} KB:\n${res.offsets.take(10).joinToString("\n")}"
                                        else res.error,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        color = if (res.ok) pal.green else pal.crimson
                                    )
                                }
                            }
                        }
                    }
                    item { CoreBusAndHudPanel(state = state, onAction = onAction) }
                    item {
                        SectionCard(title = "/proc/self/maps (${filteredMaps.size})") {
                            CoreMapFilterBar(query = mapFilter, onQueryChange = { mapFilter = it })
                        }
                    }
                    items(filteredMaps.take(45), key = { "${it.base}_${it.path}" }) { mod ->
                        CoreMapModuleCard(
                            mod = mod,
                            onClick = {
                                onAction(SplicerAction.AnalyzeInProcessModule(mod))
                                subTab = 0
                            }
                        )
                    }
                }
            }
        }
    }
}
