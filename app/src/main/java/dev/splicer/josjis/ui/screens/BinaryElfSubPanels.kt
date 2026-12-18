package dev.splicer.josjis.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.splicer.josjis.ui.SplicerAction
import dev.splicer.josjis.ui.SplicerUiState
import dev.splicer.josjis.ui.components.CodeSurface
import dev.splicer.josjis.ui.components.KeyValueRow
import dev.splicer.josjis.ui.components.SectionCard
import dev.splicer.josjis.ui.components.SplicerOutlineButton
import dev.splicer.josjis.ui.components.StatusChip
import dev.splicer.josjis.ui.theme.SplicerColors

@Composable
fun ElfHeaderAndAobPanel(
    state: SplicerUiState,
    onAction: (SplicerAction) -> Unit
) {
    val pal = SplicerColors
    val elf = state.elfReport
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(title = "ELF64 / ELF32 Header & AOB Scanner") {
            if (elf == null || !elf.ok) {
                Text(
                    text = elf?.error ?: "Select a native .so from Apps or tap Open ELF above.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = pal.textMuted
                )
            } else {
                KeyValueRow("Format / Arch", "ELF${elf.bits} · ${elf.arch}")
                KeyValueRow("File Size", "${elf.fileSize} bytes")
                KeyValueRow("Entry Offset", elf.entryHex)
                KeyValueRow("RELRO / NX", "${elf.relro} · NX=${elf.nxStack} · PIE=${elf.isPie}")
                KeyValueRow("Imports / Exports", "${elf.importCount} / ${elf.exportCount}")
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = state.elfAobQuery,
                    onValueChange = { onAction(SplicerAction.UpdateElfAobQuery(it)) },
                    label = { Text("AOB Pattern (e.g. FD 7B ?? A9)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                SplicerOutlineButton(
                    text = "Scan",
                    accent = pal.cyan,
                    onClick = { onAction(SplicerAction.RunElfAobScan) }
                )
            }
            state.elfAobReport?.let { rep ->
                Spacer(modifier = Modifier.height(8.dp))
                CodeSurface(scrollable = true) {
                    Text(
                        text = if (rep.ok) "Matched ${rep.hitCount} offset(s):\n${rep.hits.joinToString("\n") { "${it.fileOffset}  (RVA ${it.rva})" }}" else rep.error,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        color = if (rep.ok) pal.green else pal.crimson
                    )
                }
            }
        }
        if (elf != null && elf.neededLibs.isNotEmpty()) {
            SectionCard(title = "DT_NEEDED Libraries (${elf.neededLibs.size})") {
                elf.neededLibs.take(28).forEach { lib ->
                    KeyValueRow("NEEDED", lib)
                }
            }
        }
    }
}

@Composable
fun ElfSymbolsPanel(
    state: SplicerUiState,
    onAction: (SplicerAction) -> Unit
) {
    val pal = SplicerColors
    SectionCard(title = "Dynamic & Exported Symbols (${state.elfSymbols.size})") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = state.elfSymbolFilter,
                onValueChange = { onAction(SplicerAction.UpdateElfSymbolFilter(it)) },
                label = { Text("Filter symbols (JNI, ssl, fopen)") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            SplicerOutlineButton("Search", { onAction(SplicerAction.SearchElfSymbols) }, accent = pal.cyan)
        }
        Spacer(modifier = Modifier.height(8.dp))
        if (state.elfSymbols.isEmpty()) {
            Text("No symbols matched. Tap Search or clear the filter.", color = pal.textMuted)
        } else {
            state.elfSymbols.take(60).forEach { sym ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            val lib = state.activeElfLabel.ifBlank { "libtarget.so" }
                            onAction(SplicerAction.GenerateHookFromSymbol(lib, sym))
                        }
                        .padding(vertical = 6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = sym.name,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                            color = pal.cyan,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 6.dp)
                        )
                        StatusChip(sym.direction, if (sym.direction == "EXP") pal.green else pal.amber)
                    }
                    Text(
                        text = "RVA ${sym.rva} · ${sym.size} B · tap to generate Frida stub",
                        fontSize = 10.5.sp,
                        color = pal.textMuted
                    )
                }
            }
        }
    }
}

@Composable
fun ElfStringsPanel(
    state: SplicerUiState,
    onAction: (SplicerAction) -> Unit
) {
    val pal = SplicerColors
    val clipboard = LocalClipboardManager.current
    SectionCard(title = "ASCII Strings (${state.elfStrings.size})") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = state.elfStringFilter,
                onValueChange = { onAction(SplicerAction.UpdateElfStringFilter(it)) },
                label = { Text("Filter strings") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            SplicerOutlineButton("Find", { onAction(SplicerAction.SearchElfStrings) }, accent = pal.cyan)
        }
        Spacer(modifier = Modifier.height(8.dp))
        if (state.elfStrings.isEmpty()) {
            Text("No matching printable strings.", color = pal.textMuted)
        } else {
            state.elfStrings.take(60).forEach { s ->
                Text(
                    text = "${s.offset}  ${s.value}",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.5.sp,
                    color = pal.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { clipboard.setText(AnnotatedString(s.value)) }
                        .padding(vertical = 4.dp)
                )
            }
        }
    }
}
