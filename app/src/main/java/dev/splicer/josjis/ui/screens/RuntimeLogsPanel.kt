package dev.splicer.josjis.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.splicer.josjis.domain.LogCategory
import dev.splicer.josjis.domain.SplicerLogHub
import dev.splicer.josjis.ui.SplicerAction
import dev.splicer.josjis.ui.SplicerUiState
import dev.splicer.josjis.ui.components.CodeSurface
import dev.splicer.josjis.ui.components.SectionCard
import dev.splicer.josjis.ui.components.SplicerOutlineButton
import dev.splicer.josjis.ui.theme.SplicerColors

@Composable
fun RuntimeLogsPanel(
    state: SplicerUiState,
    scriptOnly: Boolean,
    onAction: (SplicerAction) -> Unit
) {
    val pal = SplicerColors
    val clipboard = LocalClipboardManager.current
    val allEntries by SplicerLogHub.entries.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }

    val filtered = allEntries.filter { entry ->
        val categoryMatch = if (scriptOnly) {
            entry.category == LogCategory.SCRIPT
        } else {
            entry.category != LogCategory.SCRIPT
        }
        categoryMatch && (query.isBlank() ||
            entry.message.contains(query, ignoreCase = true) ||
            entry.category.tag.contains(query, ignoreCase = true))
    }

    val renderedBody = if (scriptOnly) {
        val sandboxTail = state.lastSandboxResult?.logs.orEmpty()
        buildList {
            filtered.forEach { add("${it.timestamp} [${it.category.tag}] ${it.message}") }
            if (isEmpty() && sandboxTail.isNotEmpty()) addAll(sandboxTail)
        }.joinToString("\n")
    } else {
        buildList {
            filtered.forEach { add("${it.timestamp} [${it.category.tag}] ${it.message}") }
            if (state.ledger.isNotEmpty()) {
                add("")
                add("=== Splice Ledger (${state.ledger.size}) ===")
                state.ledger.forEach { add("#${it.id} [${it.state}] ${it.label} @ ${it.address}") }
            }
            if (state.daemonLogs.isNotEmpty()) {
                add("")
                add("=== Daemon Ring-Buffer (${state.daemonLogs.size}) ===")
                addAll(state.daemonLogs)
            }
        }.joinToString("\n")
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text(if (scriptOnly) "Filter script logs" else "Filter engine & daemon logs") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Clear")
                    }
                }
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        SectionCard(title = if (scriptOnly) "Script Execution Logs (${filtered.size})" else "System, Daemon & Ledger Logs") {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SplicerOutlineButton(
                    text = "Copy Logs",
                    onClick = { clipboard.setText(AnnotatedString(renderedBody.ifBlank { "(empty)" })) },
                    accent = pal.cyan,
                    modifier = Modifier.weight(1f)
                )
                SplicerOutlineButton(
                    text = "Clear Logs",
                    onClick = { onAction(SplicerAction.ClearRuntimeLogs) },
                    modifier = Modifier.weight(1f)
                )
            }
            if (!scriptOnly) {
                Spacer(modifier = Modifier.height(6.dp))
                SplicerOutlineButton(
                    text = "Pull Daemon Ring-Buffer",
                    onClick = { onAction(SplicerAction.RefreshDaemonLogs) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            if (renderedBody.isBlank()) {
                Text(
                    text = if (scriptOnly) {
                        "No script output yet. Run a script in Scripts -> Run Sandbox or toggle Floating Window."
                    } else {
                        "No engine or daemon logs yet. Run Self-Splice, AOB Scan, or Probe Daemon."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = pal.textMuted
                )
            } else {
                CodeSurface(scrollable = false) {
                    Text(
                        text = renderedBody,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = pal.textPrimary
                    )
                }
            }
        }
    }
}
