package dev.splicer.josjis.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.splicer.josjis.domain.FindingSeverity
import dev.splicer.josjis.ui.SplicerAction
import dev.splicer.josjis.ui.SplicerUiState
import dev.splicer.josjis.ui.components.CompactActionChip
import dev.splicer.josjis.ui.components.JsSyntaxVisualTransformation
import dev.splicer.josjis.ui.components.SectionCard
import dev.splicer.josjis.ui.components.SegmentedTabStrip
import dev.splicer.josjis.ui.components.SplicerHostCallbacks
import dev.splicer.josjis.ui.components.StatusChip
import dev.splicer.josjis.ui.theme.SplicerColors

/**
 * Scripts tab: clean `.js` file list by default, opening a focused JsHook-style IDE editor when tapped.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HookLabScreen(
    state: SplicerUiState,
    onAction: (SplicerAction) -> Unit,
    callbacks: SplicerHostCallbacks = SplicerHostCallbacks()
) {
    if (!state.isScriptEditorOpen) {
        ScriptStorePanel(state = state, onAction = onAction, callbacks = callbacks)
        return
    }

    val pal = SplicerColors
    var editorSubTab by rememberSaveable { mutableIntStateOf(0) }
    var showMenu by rememberSaveable { mutableStateOf(false) }
    var showBindDialog by rememberSaveable { mutableStateOf(false) }
    var auditExpanded by rememberSaveable { mutableStateOf(false) }

    BackHandler(enabled = true) {
        onAction(SplicerAction.CloseScriptEditor)
    }

    val audit = state.scriptAudit
    val critCount = audit.findings.count { it.severity == FindingSeverity.CRITICAL }
    val warnCount = audit.findings.count { it.severity == FindingSeverity.WARNING }
    val auditColor = when {
        critCount > 0 -> pal.crimson
        warnCount > 0 -> pal.amber
        else -> pal.green
    }
    val scriptIdKey = state.scriptName.trim().ifBlank { "custom_script" }
    val boundPkgCount = state.scriptBindings.boundPackagesForScript(scriptIdKey).size

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            windowInsets = WindowInsets(0, 0, 0, 0),
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = pal.chassis,
                titleContentColor = pal.textPrimary
            ),
            navigationIcon = {
                IconButton(onClick = { onAction(SplicerAction.CloseScriptEditor) }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to list", tint = pal.textPrimary)
                }
            },
            title = {
                Text(
                    text = "$scriptIdKey.js",
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    color = pal.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            actions = {
                CompactActionChip(
                    text = "Test",
                    accent = pal.green,
                    onClick = {
                        onAction(SplicerAction.RunScriptInSandbox)
                        editorSubTab = 1
                    }
                )
                Spacer(modifier = Modifier.width(6.dp))
                CompactActionChip(
                    text = "Save",
                    accent = pal.cyan,
                    onClick = { onAction(SplicerAction.SaveCurrentScript) }
                )
                Box {
                    IconButton(onClick = { showMenu = true }) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = "Editor options", tint = pal.textPrimary)
                    }
                    DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("Bind to APKs ($boundPkgCount)") },
                            onClick = {
                                showMenu = false
                                showBindDialog = true
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Check Frida Bundle") },
                            onClick = {
                                showMenu = false
                                onAction(SplicerAction.BundleCurrentScript)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Export .js File") },
                            onClick = {
                                showMenu = false
                                onAction(SplicerAction.RequestExportScriptToStorage(scriptId = null, asFridaBundle = false))
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Export Frida Bundle") },
                            onClick = {
                                showMenu = false
                                onAction(SplicerAction.ExportFridaBundle)
                            }
                        )
                    }
                }
            }
        )

        SegmentedTabStrip(
            tabs = listOf("Code", "Console", "Classes"),
            selectedIndex = editorSubTab,
            onSelect = { editorSubTab = it }
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when (editorSubTab) {
                0 -> {
                    item {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedTextField(
                                value = state.scriptName,
                                onValueChange = { onAction(SplicerAction.UpdateScriptName(it)) },
                                label = { Text("Script ID") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            CompactActionChip(
                                text = if (boundPkgCount > 0) "Bind ($boundPkgCount)" else "Bind APKs",
                                accent = pal.cyan,
                                onClick = { showBindDialog = true }
                            )
                        }
                    }

                    item {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(pal.surface)
                                .border(1.dp, auditColor.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                .clickable { auditExpanded = !auditExpanded }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = if (audit.findings.isEmpty()) "Static Audit Clean · ${audit.hookCount} hook(s)"
                                else "$critCount critical · $warnCount warn (tap to view)",
                                style = MaterialTheme.typography.labelMedium,
                                color = pal.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            )
                            StatusChip("${audit.score}/100", auditColor)
                        }
                        if (auditExpanded && audit.findings.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            SectionCard(title = "Audit Findings") {
                                audit.findings.take(6).forEach { f ->
                                    val c = if (f.severity == FindingSeverity.CRITICAL) pal.crimson else pal.amber
                                    Text(
                                        text = "L${f.line} [${f.code}] ${f.summary}",
                                        fontSize = 11.5.sp,
                                        color = c,
                                        modifier = Modifier.padding(vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }

                    item {
                        val jsTransform = remember(pal) { JsSyntaxVisualTransformation(pal) }
                        val linesCount = remember(state.scriptSource) { state.scriptSource.lines().size }
                        OutlinedTextField(
                            value = state.scriptSource,
                            onValueChange = { onAction(SplicerAction.UpdateScriptSource(it)) },
                            label = { Text("JavaScript ($linesCount lines · ${state.scriptSource.length} chars)") },
                            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = pal.textPrimary),
                            visualTransformation = jsTransform,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 300.dp, max = 540.dp)
                        )
                    }
                }

                1 -> item { HookLabConsolePanel(state = state, onAction = onAction) }
                else -> item { HookLabClassesPanel(state = state, onAction = onAction) }
            }
        }
    }

    if (showBindDialog) {
        ScriptBindDialog(
            scriptId = scriptIdKey,
            state = state,
            onAction = onAction,
            onDismiss = { showBindDialog = false }
        )
    }
}
