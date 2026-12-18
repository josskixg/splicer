package dev.splicer.josjis.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.splicer.josjis.domain.FrameworkKind
import dev.splicer.josjis.ui.theme.SplicerColors

/**
 * Dialog triggered by the `🔗` icon in `Framework Runtime` to paste a direct binary/archive
 * link or custom GitHub Release/Fork URL.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FrameworkUrlInstallDialog(
    initialKind: FrameworkKind = FrameworkKind.FRIDA_MOD,
    onDismiss: () -> Unit,
    onInstall: (FrameworkKind, String) -> Unit
) {
    val pal = SplicerColors
    val clipboard = LocalClipboardManager.current
    var selectedKindId by rememberSaveable { mutableStateOf(initialKind.id) }
    var urlInput by rememberSaveable { mutableStateOf("") }
    val selectedKind = FrameworkKind.fromId(selectedKindId) ?: initialKind

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = pal.surface,
        title = { Text("Install Runtime from URL", color = pal.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Paste a direct .xz/.gz/.zip/.so/ELF binary URL or a GitHub Fork/Release URL.",
                    fontSize = 12.sp,
                    color = pal.textMuted
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FrameworkKind.entries.forEach { k ->
                        FilterChip(
                            selected = k == selectedKind,
                            onClick = { selectedKindId = k.id },
                            label = { Text(k.title, maxLines = 1) }
                        )
                    }
                }
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    label = { Text("Download or GitHub Release URL") },
                    placeholder = {
                        Text(
                            "https://github.com/...",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp
                        )
                    },
                    singleLine = true,
                    trailingIcon = {
                        TextButton(onClick = {
                            clipboard.getText()?.text?.trim()?.takeIf { it.isNotEmpty() }?.let { urlInput = it }
                        }) {
                            Text("Paste", fontSize = 12.sp, color = pal.cyan)
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = urlInput.trim().isNotEmpty(),
                onClick = { onInstall(selectedKind, urlInput.trim()) }
            ) {
                Text("Install", color = pal.cyan)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = pal.textMuted)
            }
        }
    )
}
