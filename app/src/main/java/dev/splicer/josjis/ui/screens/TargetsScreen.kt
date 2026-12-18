package dev.splicer.josjis.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.splicer.josjis.domain.FrameworkKind
import dev.splicer.josjis.domain.InstalledTargetApp
import dev.splicer.josjis.ui.SplicerAction
import dev.splicer.josjis.ui.SplicerUiState
import dev.splicer.josjis.ui.components.AppLauncherIcon
import dev.splicer.josjis.ui.components.FlatDivider
import dev.splicer.josjis.ui.components.SegmentedTabStrip
import dev.splicer.josjis.ui.components.SplicerHostCallbacks
import dev.splicer.josjis.ui.theme.SplicerColors

/**
 * Clean flat Material 3 App Scope list: User|System tabs, search, and hairline-separated rows.
 */
@Composable
fun TargetsScreen(
    state: SplicerUiState,
    onAction: (SplicerAction) -> Unit,
    callbacks: SplicerHostCallbacks = SplicerHostCallbacks()
) {
    val pal = SplicerColors
    val query = state.targetSearch.trim().lowercase()

    val filtered = remember(state.targets, state.includeSystemApps, query, state.armedPackages, state.scriptBindings) {
        state.targets
            .filter { if (state.includeSystemApps) it.isSystemApp else !it.isSystemApp }
            .filter { query.isEmpty() || it.label.lowercase().contains(query) || it.packageName.lowercase().contains(query) }
            .sortedWith(
                compareByDescending<InstalledTargetApp> {
                    it.packageName in state.armedPackages || state.scriptBindings.effectiveScriptIds(it.packageName).isNotEmpty()
                }.thenBy { it.label.lowercase() }
            )
    }

    val activeFw = state.frameworks.firstOrNull { it.running } ?: state.frameworks.firstOrNull { it.enabled && it.installed }
    val shizukuReady = state.privilege.shizukuPermissionGranted || state.privilege.shizukuBinderAlive

    state.targetForensics?.let { report ->
        TargetForensicsSheet(
            report = report,
            isArmed = report.packageName in state.armedPackages,
            canExecRoot = state.privilege.canExecRoot,
            canExecShell = state.privilege.canExecShell,
            execLabel = state.privilege.execLabel,
            fridaInjectInstalled = state.frameworks.any { it.kind == FrameworkKind.FRIDA_INJECT && it.installed },
            isInjectingThisApp = state.activeInjectPackage == report.packageName,
            activePort = activeFw?.listenPort ?: 27042,
            lastBundlePath = state.lastExportedBundlePath,
            allScripts = state.savedScripts,
            bindings = state.scriptBindings,
            onAction = onAction
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        SegmentedTabStrip(
            tabs = listOf("User Apps", "System Apps"),
            selectedIndex = if (state.includeSystemApps) 1 else 0,
            onSelect = { onAction(SplicerAction.SetIncludeSystemApps(it == 1)) }
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 10.dp, bottom = 24.dp)
        ) {
            item {
                OutlinedTextField(
                    value = state.targetSearch,
                    onValueChange = { onAction(SplicerAction.UpdateTargetSearch(it)) },
                    placeholder = { Text("Search apps or package name") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val runtimeText = when {
                        activeFw?.running == true -> "${activeFw.kind.title} :${activeFw.listenPort}"
                        state.status.suFound -> "Root ready"
                        state.privilege.canExecRoot -> "Shizuku Root"
                        state.privilege.canExecShell -> "Shizuku UID 2000"
                        shizukuReady -> "Shizuku"
                        else -> "Sandbox"
                    }
                    Text(
                        text = "${filtered.size} apps · ${state.armedPackages.size} armed · $runtimeText",
                        style = MaterialTheme.typography.labelMedium,
                        color = pal.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (state.privilege.shizukuInstalled && !state.privilege.shizukuPermissionGranted) {
                        TextButton(onClick = callbacks.onRequestShizukuPermission) {
                            Text("Grant Shizuku", fontSize = 12.sp)
                        }
                    } else {
                        TextButton(onClick = { onAction(SplicerAction.OpenFrameworkTab) }) {
                            Text("Framework", fontSize = 12.sp)
                        }
                    }
                }
                FlatDivider()
            }

            items(filtered.take(120), key = { it.packageName }) { app ->
                val armed = app.packageName in state.armedPackages
                val boundCount = state.scriptBindings.effectiveScriptIds(app.packageName).size
                TargetAppRow(
                    app = app,
                    armed = armed,
                    boundCount = boundCount,
                    onOpenSheet = {
                        onAction(SplicerAction.SelectTarget(app))
                        onAction(SplicerAction.InspectTargetForensics(app))
                    },
                    onToggleArmed = { onAction(SplicerAction.ToggleTargetArmed(app.packageName)) }
                )
                FlatDivider()
            }
        }
    }
}

@Composable
private fun TargetAppRow(
    app: InstalledTargetApp,
    armed: Boolean,
    boundCount: Int,
    onOpenSheet: () -> Unit,
    onToggleArmed: () -> Unit
) {
    val pal = SplicerColors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenSheet)
            .padding(vertical = 11.dp)
    ) {
        AppLauncherIcon(packageName = app.packageName, fallbackLabel = app.label)
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(
                text = app.label,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = pal.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = if (boundCount > 0) "${app.packageName} · $boundCount .js" else app.packageName,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.5.sp,
                color = if (boundCount > 0) pal.cyan else pal.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Switch(checked = armed, onCheckedChange = { onToggleArmed() })
    }
}
