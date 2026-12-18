package dev.splicer.josjis.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.splicer.josjis.ui.SplicerAction
import dev.splicer.josjis.ui.SplicerUiState
import dev.splicer.josjis.ui.theme.SplicerColors

@Composable
fun ScriptBindDialog(
    scriptId: String,
    state: SplicerUiState,
    onAction: (SplicerAction) -> Unit,
    onDismiss: () -> Unit
) {
    val pal = SplicerColors
    var query by rememberSaveable { mutableStateOf("") }
    val snap = state.scriptBindings
    val isGlobal = scriptId in snap.globalScripts
    val boundPkgs = snap.boundPackagesForScript(scriptId)

    val sortedApps = state.targets
        .filter { app ->
            query.isBlank() ||
                app.label.contains(query, ignoreCase = true) ||
                app.packageName.contains(query, ignoreCase = true)
        }
        .sortedWith(
            compareByDescending<dev.splicer.josjis.domain.InstalledTargetApp> { it.packageName in boundPkgs }
                .thenByDescending { it.packageName in state.armedPackages }
                .thenBy { it.isSystemApp }
                .thenBy { it.label.lowercase() }
        )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = pal.surface,
        titleContentColor = pal.textPrimary,
        textContentColor = pal.textMuted,
        title = { Text("Bind $scriptId.js -> APKs", maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(pal.elevated)
                        .border(1.dp, if (isGlobal) pal.cyan else pal.border, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                        Text("Global (All Armed Apps)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = pal.textPrimary)
                        Text("${boundPkgs.size} direct APK(s) bound", fontSize = 11.sp, color = pal.textMuted)
                    }
                    Switch(checked = isGlobal, onCheckedChange = { onAction(SplicerAction.ToggleGlobalScriptBinding(scriptId)) })
                }

                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Filter package or app name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(sortedApps.take(60), key = { it.packageName }) { app ->
                        val checked = app.packageName in boundPkgs
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onAction(SplicerAction.ToggleAppScriptBinding(app.packageName, scriptId)) }
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { onAction(SplicerAction.ToggleAppScriptBinding(app.packageName, scriptId)) }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(app.label, fontSize = 13.sp, color = pal.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(app.packageName, fontSize = 11.sp, color = pal.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done", color = pal.cyan, fontWeight = FontWeight.Bold) }
        }
    )
}
