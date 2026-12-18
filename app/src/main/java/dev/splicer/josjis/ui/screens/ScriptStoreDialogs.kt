package dev.splicer.josjis.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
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
import dev.splicer.josjis.ui.theme.SplicerColors

@Composable
fun NewScriptDialog(
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit
) {
    val pal = SplicerColors
    var newName by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = pal.surface,
        title = { Text("New Script", color = pal.textPrimary) },
        text = {
            OutlinedTextField(
                value = newName,
                onValueChange = { newName = it },
                label = { Text("File name (.js)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(onClick = { onCreate(newName.ifBlank { "custom_probe" }) }) {
                Text("Create", color = pal.cyan)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = pal.textMuted)
            }
        }
    )
}

@Composable
fun RenameScriptDialog(
    oldId: String,
    onDismiss: () -> Unit,
    onRename: (String) -> Unit
) {
    val pal = SplicerColors
    var renameTarget by rememberSaveable(oldId) { mutableStateOf(oldId) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = pal.surface,
        title = { Text("Rename $oldId.js", color = pal.textPrimary) },
        text = {
            OutlinedTextField(
                value = renameTarget,
                onValueChange = { renameTarget = it },
                label = { Text("New name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(onClick = { if (renameTarget.isNotBlank()) onRename(renameTarget) else onDismiss() }) {
                Text("Rename", color = pal.cyan)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = pal.textMuted)
            }
        }
    )
}

@Composable
fun ScriptUrlImportDialog(
    onDismiss: () -> Unit,
    onImport: (url: String, customName: String) -> Unit
) {
    val pal = SplicerColors
    val clipboard = LocalClipboardManager.current
    var urlInput by rememberSaveable { mutableStateOf("") }
    var customName by rememberSaveable { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = pal.surface,
        title = { Text("Import .js from URL", color = pal.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Paste a raw script URL, GitHub blob link, or Gist link.",
                    fontSize = 12.sp,
                    color = pal.textMuted
                )
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    label = { Text("Script URL") },
                    placeholder = { Text("https://raw.githubusercontent.com/...", fontFamily = FontFamily.Monospace, fontSize = 12.sp) },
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
                OutlinedTextField(
                    value = customName,
                    onValueChange = { customName = it },
                    label = { Text("Optional file name (.js)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = urlInput.trim().isNotEmpty(),
                onClick = { onImport(urlInput.trim(), customName.trim()) }
            ) {
                Text("Import", color = pal.cyan)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = pal.textMuted)
            }
        }
    )
}
