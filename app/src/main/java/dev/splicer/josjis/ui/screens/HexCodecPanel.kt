package dev.splicer.josjis.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.splicer.josjis.ui.SplicerAction
import dev.splicer.josjis.ui.SplicerUiState
import dev.splicer.josjis.ui.components.AdaptiveActionRow
import dev.splicer.josjis.ui.components.CodeSurface
import dev.splicer.josjis.ui.components.MetricBadge
import dev.splicer.josjis.ui.components.SectionCard
import dev.splicer.josjis.ui.components.SplicerOutlineButton
import dev.splicer.josjis.ui.theme.SplicerColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HexCodecPanel(
    state: SplicerUiState,
    onAction: (SplicerAction) -> Unit
) {
    val pal = SplicerColors
    val clipboard = LocalClipboardManager.current

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(title = "Hex & ASCII Inspector · ${state.activeElfLabel.ifBlank { "No binary" }}") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = state.hexOffsetInput,
                    onValueChange = { onAction(SplicerAction.UpdateHexOffset(it)) },
                    label = { Text("Offset (hex or dec)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                SplicerOutlineButton(
                    text = "Jump",
                    onClick = { onAction(SplicerAction.LoadHexDump(state.hexOffsetInput)) },
                    accent = pal.cyan
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val cur = parseOffsetSafe(state.hexOffsetInput)
                SplicerOutlineButton(
                    text = "0x0",
                    onClick = { onAction(SplicerAction.LoadHexDump("0x0")) },
                    modifier = Modifier.weight(1f)
                )
                SplicerOutlineButton(
                    text = "-256B",
                    onClick = { onAction(SplicerAction.LoadHexDump("0x${(cur - 256L).coerceAtLeast(0L).toString(16)}")) },
                    modifier = Modifier.weight(1f)
                )
                SplicerOutlineButton(
                    text = "+256B",
                    onClick = { onAction(SplicerAction.LoadHexDump("0x${(cur + 256L).toString(16)}")) },
                    modifier = Modifier.weight(1f)
                )
            }

            val dump = state.hexDump
            if (dump != null && dump.ok) {
                Spacer(modifier = Modifier.height(8.dp))
                CodeSurface(scrollable = true) {
                    Text(
                        text = dump.lines.joinToString("\n"),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        lineHeight = 14.sp,
                        color = pal.cyan
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                val ins = dump.inspector
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MetricBadge("u8 / u16", "${ins.u8} / ${ins.u16}", pal.textPrimary, Modifier.weight(1f))
                    MetricBadge("i32 / u32", "${ins.i32} / ${ins.u32}", pal.textPrimary, Modifier.weight(1f))
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "u64=${ins.u64Hex} · f32=${"%.4f".format(ins.f32)} · f64=${"%.4f".format(ins.f64)}",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = pal.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = dump?.error?.ifBlank { "Open a .so above or select one from Apps -> Dissect." }
                        ?: "Open a .so above or select one from Apps -> Dissect.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = pal.textMuted
                )
            }
        }

        SectionCard(title = "Codec, Hash & Endianness Workbench") {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf("UTF8", "HEX", "BASE64").forEach { mode ->
                    FilterChip(
                        selected = state.codecMode == mode,
                        onClick = { onAction(SplicerAction.SelectCodecMode(mode)) },
                        label = { Text(mode, maxLines = 1) }
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                if (maxWidth < 310.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = state.codecInput,
                            onValueChange = { onAction(SplicerAction.UpdateCodecInput(it)) },
                            label = { Text("Input (${state.codecMode})") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = state.codecXorHex,
                            onValueChange = { onAction(SplicerAction.UpdateCodecXorKey(it)) },
                            label = { Text("XOR Key (Hex)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                } else {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = state.codecInput,
                            onValueChange = { onAction(SplicerAction.UpdateCodecInput(it)) },
                            label = { Text("Input (${state.codecMode})") },
                            singleLine = true,
                            modifier = Modifier.weight(1.8f)
                        )
                        OutlinedTextField(
                            value = state.codecXorHex,
                            onValueChange = { onAction(SplicerAction.UpdateCodecXorKey(it)) },
                            label = { Text("XOR") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            val out = state.codecOutput
            CodeSurface(scrollable = true) {
                val body = if (out.error.isNotEmpty()) {
                    "Parse Error: ${out.error}"
                } else {
                    "UTF-8  : ${out.utf8}\n" +
                        "Hex    : ${out.hex}\n" +
                        "Base64 : ${out.base64}\n" +
                        "CRC32  : ${out.crc32Hex}\n" +
                        "MD5    : ${out.md5Hex}\n" +
                        "SHA256 : ${out.sha256Hex}\n" +
                        "Int32  : ${out.int32LeHex} · Float32: ${out.float32LeHex}\n" +
                        "XOR    : ${out.xorPreview}"
                }
                Text(
                    text = body,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = if (out.error.isNotEmpty()) pal.crimson else pal.green
                )
            }
            if (out.error.isEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                AdaptiveActionRow(
                    first = { mod ->
                        SplicerOutlineButton(
                            text = "Copy SHA256",
                            onClick = { clipboard.setText(AnnotatedString(out.sha256Hex)) },
                            accent = pal.cyan,
                            modifier = mod
                        )
                    },
                    second = { mod ->
                        SplicerOutlineButton(
                            text = "Copy Hex",
                            onClick = { clipboard.setText(AnnotatedString(out.hex)) },
                            modifier = mod
                        )
                    }
                )
            }
        }
    }
}

private fun parseOffsetSafe(raw: String): Long {
    val clean = raw.trim().removePrefix("0x").removePrefix("0X")
    return clean.toLongOrNull(16) ?: raw.trim().toLongOrNull() ?: 0L
}
