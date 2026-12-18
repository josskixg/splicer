package dev.splicer.josjis.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.splicer.josjis.domain.SavedScriptItem
import dev.splicer.josjis.ui.SplicerAction
import dev.splicer.josjis.ui.SplicerUiState
import dev.splicer.josjis.ui.components.FlatDivider
import dev.splicer.josjis.ui.components.SplicerHostCallbacks
import dev.splicer.josjis.ui.theme.SplicerColors

/**
 * Clean flat Material 3 `.js` script list with aligned right-edge `MoreVert` axis, `🔗` URL import, and `+` FAB.
 */
@Composable
fun ScriptStorePanel(
    state: SplicerUiState,
    onAction: (SplicerAction) -> Unit,
    callbacks: SplicerHostCallbacks
) {
    val pal = SplicerColors
    var showHeaderMenu by rememberSaveable { mutableStateOf(false) }
    var showCreateDialog by rememberSaveable { mutableStateOf(false) }
    var showUrlDialog by rememberSaveable { mutableStateOf(false) }
    var renameSourceId by rememberSaveable { mutableStateOf<String?>(null) }
    var bindScriptId by rememberSaveable { mutableStateOf<String?>(null) }

    val q = state.scriptStoreQuery.trim().lowercase()
    val filtered = state.savedScripts.filter {
        q.isEmpty() || it.id.lowercase().contains(q) || it.name.lowercase().contains(q) || it.targetPackage.lowercase().contains(q)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 8.dp, bottom = 84.dp)
        ) {
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(0.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 4.dp)
                ) {
                    OutlinedTextField(
                        value = state.scriptStoreQuery,
                        onValueChange = { onAction(SplicerAction.UpdateScriptStoreQuery(it)) },
                        placeholder = { Text("Filter ${state.savedScripts.size} scripts") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 4.dp)
                    )
                    IconButton(onClick = { showUrlDialog = true }) {
                        Icon(Icons.Rounded.Link, contentDescription = "Import .js from URL", tint = pal.cyan)
                    }
                    IconButton(onClick = callbacks.onPickJsFiles) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = "Import .js", tint = pal.textPrimary)
                    }
                    Box {
                        IconButton(onClick = { showHeaderMenu = true }) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = "More", tint = pal.textPrimary)
                        }
                        DropdownMenu(expanded = showHeaderMenu, onDismissRequest = { showHeaderMenu = false }) {
                            DropdownMenuItem(
                                text = { Text("Import .js from URL") },
                                onClick = { showHeaderMenu = false; showUrlDialog = true }
                            )
                            DropdownMenuItem(
                                text = { Text("Import .js File") },
                                onClick = { showHeaderMenu = false; callbacks.onPickJsFiles() }
                            )
                            DropdownMenuItem(
                                text = { Text("Import Folder") },
                                onClick = { showHeaderMenu = false; callbacks.onPickJsFolder() }
                            )
                            DropdownMenuItem(
                                text = { Text("Restore Starter Scripts") },
                                onClick = { showHeaderMenu = false; onAction(SplicerAction.RestoreStarterScripts) }
                            )
                            DropdownMenuItem(
                                text = { Text("Import Curated Catalog") },
                                onClick = { showHeaderMenu = false; onAction(SplicerAction.ImportBundledCatalog) }
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                FlatDivider(modifier = Modifier.padding(horizontal = 16.dp))
            }

            if (filtered.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = if (state.savedScripts.isEmpty()) "No scripts yet" else "No scripts match '${state.scriptStoreQuery}'",
                            color = pal.textMuted,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        if (state.savedScripts.isEmpty()) {
                            TextButton(onClick = { onAction(SplicerAction.RestoreStarterScripts) }) {
                                Text("Restore Starter Scripts")
                            }
                        }
                    }
                }
            } else {
                items(filtered, key = { it.id }) { item ->
                    val isGlobal = item.id in state.scriptBindings.globalScripts
                    val pkgCount = state.scriptBindings.boundPackagesForScript(item.id).size
                    ScriptFileRow(
                        item = item,
                        isGlobal = isGlobal,
                        boundPkgCount = pkgCount,
                        onTapOpen = { onAction(SplicerAction.LoadSavedScript(item)) },
                        onBindApps = { bindScriptId = item.id },
                        onToggleGlobal = { onAction(SplicerAction.ToggleGlobalScriptBinding(item.id)) },
                        onRename = { renameSourceId = item.id },
                        onExportRaw = { onAction(SplicerAction.RequestExportScriptToStorage(item.id, asFridaBundle = false)) },
                        onExportBundle = { onAction(SplicerAction.RequestExportScriptToStorage(item.id, asFridaBundle = true)) },
                        onDelete = { onAction(SplicerAction.DeleteSavedScript(item.id)) }
                    )
                    FlatDivider(modifier = Modifier.padding(horizontal = 16.dp))
                }
            }
        }

        FloatingActionButton(
            onClick = { showCreateDialog = true },
            containerColor = pal.cyan,
            contentColor = pal.onAccent,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
        ) {
            Icon(Icons.Rounded.Add, contentDescription = "New script")
        }
    }

    if (showCreateDialog) {
        NewScriptDialog(
            onDismiss = { showCreateDialog = false },
            onCreate = { name ->
                onAction(SplicerAction.CreateBlankScript(name, ""))
                showCreateDialog = false
            }
        )
    }

    if (showUrlDialog) {
        ScriptUrlImportDialog(
            onDismiss = { showUrlDialog = false },
            onImport = { url, name ->
                showUrlDialog = false
                onAction(SplicerAction.ImportScriptFromUrl(url, name))
            }
        )
    }

    renameSourceId?.let { oldId ->
        RenameScriptDialog(
            oldId = oldId,
            onDismiss = { renameSourceId = null },
            onRename = { newName ->
                onAction(SplicerAction.RenameSavedScript(oldId, newName))
                renameSourceId = null
            }
        )
    }

    bindScriptId?.let { sid ->
        ScriptBindDialog(scriptId = sid, state = state, onAction = onAction, onDismiss = { bindScriptId = null })
    }
}

@Composable
private fun ScriptFileRow(
    item: SavedScriptItem,
    isGlobal: Boolean,
    boundPkgCount: Int,
    onTapOpen: () -> Unit,
    onBindApps: () -> Unit,
    onToggleGlobal: () -> Unit,
    onRename: () -> Unit,
    onExportRaw: () -> Unit,
    onExportBundle: () -> Unit,
    onDelete: () -> Unit
) {
    val pal = SplicerColors
    var menuOpen by rememberSaveable(item.id) { mutableStateOf(false) }
    val lineCount = item.code.lines().size
    val meta = buildString {
        append("$lineCount lines")
        if (boundPkgCount > 0) append(" · $boundPkgCount APK")
        if (isGlobal) append(" · Global")
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onTapOpen)
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)
    ) {
        Icon(Icons.Rounded.Code, contentDescription = null, tint = pal.cyan, modifier = Modifier.size(20.dp))
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "${item.id}.js",
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium,
                fontSize = 14.sp,
                color = pal.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = meta,
                fontSize = 12.sp,
                color = if (boundPkgCount > 0 || isGlobal) pal.cyan else pal.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Rounded.MoreVert, contentDescription = "Script actions", tint = pal.textMuted)
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(text = { Text("Edit") }, onClick = { menuOpen = false; onTapOpen() })
                DropdownMenuItem(text = { Text("Bind to APKs ($boundPkgCount)") }, onClick = { menuOpen = false; onBindApps() })
                DropdownMenuItem(
                    text = { Text(if (isGlobal) "Disable Global" else "Enable Global") },
                    onClick = { menuOpen = false; onToggleGlobal() }
                )
                DropdownMenuItem(text = { Text("Rename") }, onClick = { menuOpen = false; onRename() })
                DropdownMenuItem(text = { Text("Export .js") }, onClick = { menuOpen = false; onExportRaw() })
                DropdownMenuItem(text = { Text("Export Frida Bundle") }, onClick = { menuOpen = false; onExportBundle() })
                DropdownMenuItem(text = { Text("Delete", color = pal.crimson) }, onClick = { menuOpen = false; onDelete() })
            }
        }
    }
}
