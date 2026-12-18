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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.splicer.josjis.domain.OverlayFrameState
import dev.splicer.josjis.ui.SplicerAction
import dev.splicer.josjis.ui.SplicerUiState
import dev.splicer.josjis.ui.components.CodeSurface
import dev.splicer.josjis.ui.components.SectionCard
import dev.splicer.josjis.ui.components.SplicerOutlineButton
import dev.splicer.josjis.ui.components.StatusChip
import dev.splicer.josjis.ui.theme.SplicerColors

@Composable
fun HookLabConsolePanel(
    state: SplicerUiState,
    onAction: (SplicerAction) -> Unit
) {
    val pal = SplicerColors
    val clipboard = LocalClipboardManager.current

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (state.lastExportedBundlePath.isNotEmpty()) {
            val fileName = state.lastExportedBundlePath.substringAfterLast('/')
            val targetPkg = state.selectedTarget?.packageName ?: "<package>"
            val fridaCmd = "frida -U -f $targetPkg -l $fileName"
            SectionCard(title = "Dual-Mode Frida + jscore Bundle") {
                CodeSurface(scrollable = true) {
                    Text(
                        text = "Path : ${state.lastExportedBundlePath}\nRun  : $fridaCmd",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = pal.green
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                SplicerOutlineButton(
                    text = "Copy Frida CLI Command",
                    onClick = { clipboard.setText(AnnotatedString(fridaCmd)) },
                    accent = pal.cyan,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        SectionCard(title = "In-Process JS Sandbox Console") {
            val res = state.lastSandboxResult
            if (res == null) {
                Text(
                    text = "Tap Run Sandbox above to execute 23+ jscore APIs, Frida compat, Il2CppBridge & r2 inside Splicer's isolated WebView.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = pal.textMuted
                )
            } else {
                val primCount = OverlayFrameState.fromJson("""{"frameSeq":1,"primitives":${res.drawPrimitivesJson}}""").primitives.size
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusChip(text = if (res.ok) "SANDBOX OK" else "BLOCKED / ERR", color = if (res.ok) pal.green else pal.crimson)
                    Text(
                        text = "bus=${res.busNodesCount} · hud=$primCount · ret=${res.returnValue.ifBlank { "-" }}",
                        style = MaterialTheme.typography.labelMedium,
                        color = pal.textMuted,
                        textAlign = TextAlign.End,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(start = 8.dp)
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                CodeSurface(scrollable = false) {
                    Text(
                        text = if (res.ok) res.logs.joinToString("\n").ifBlank { "(no console output)" } else res.error,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = if (res.ok) pal.textPrimary else pal.crimson
                    )
                }
                if (res.ok && res.logs.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    SplicerOutlineButton(
                        text = "Copy Console Output",
                        onClick = { clipboard.setText(AnnotatedString(res.logs.joinToString("\n"))) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            if (state.lastBundleSummary.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(state.lastBundleSummary, style = MaterialTheme.typography.labelMedium, color = pal.green)
            }
        }
    }
}

@Composable
fun HookLabClassesPanel(
    state: SplicerUiState,
    onAction: (SplicerAction) -> Unit
) {
    val pal = SplicerColors
    SectionCard(title = "In-Process Class & Method Finder") {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = state.dexQuery,
                onValueChange = { onAction(SplicerAction.UpdateDexQuery(it)) },
                label = { Text("Class or method filter") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            SplicerOutlineButton(
                text = "Search",
                onClick = { onAction(SplicerAction.RunDexSearch) },
                accent = pal.cyan
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        if (state.dexHits.isEmpty()) {
            Text("No loadable in-process methods matched '${state.dexQuery}'.", style = MaterialTheme.typography.labelMedium, color = pal.textMuted)
        } else {
            state.dexHits.take(12).forEach { hit ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onAction(SplicerAction.InsertDexSnippet(hit.busAttachSnippet)) }
                        .padding(vertical = 5.dp)
                ) {
                    Text("${hit.className}.${hit.methodName}", fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = pal.cyan, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${hit.signature} · tap to insert Splicer.bus", fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = pal.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
