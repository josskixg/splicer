package dev.splicer.josjis.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.DataObject
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.splicer.josjis.ui.SplicerAction
import dev.splicer.josjis.ui.SplicerUiState
import dev.splicer.josjis.ui.theme.SplicerColors

data class SplicerHostCallbacks(
    val onRequestShizukuPermission: () -> Unit = {},
    val onPickJsFiles: () -> Unit = {},
    val onPickJsFolder: () -> Unit = {},
    val onSaveJsToStorage: (suggestedName: String) -> Unit = {},
    val onPickElfBinary: () -> Unit = {},
    val onPickFrameworkArchive: () -> Unit = {}
)

data class SplicerNavDest(val label: String, val subtitle: String, val icon: ImageVector)

val SplicerDestinations = listOf(
    SplicerNavDest("Home", "Overview", Icons.Rounded.Memory),
    SplicerNavDest("Apps", "Targets", Icons.Rounded.Apps),
    SplicerNavDest("Scripts", "JS Editor", Icons.Rounded.Terminal),
    SplicerNavDest("Tools", "ELF & Engine", Icons.Rounded.DataObject),
    SplicerNavDest("Logs", "Logs & MCP", Icons.AutoMirrored.Rounded.ReceiptLong)
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SplicerTopBar(
    state: SplicerUiState,
    sectionLabel: String,
    onAction: (SplicerAction) -> Unit
) {
    val pal = SplicerColors
    var menuExpanded by rememberSaveable { mutableStateOf(false) }
    val titleText = if (state.activeMainTab == 0) {
        if (state.neutralLauncherAlias) "SysNotes" else "Splicer"
    } else sectionLabel

    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = pal.chassis,
            titleContentColor = pal.textPrimary
        ),
        title = {
            Text(
                text = titleText,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = pal.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        actions = {
            IconButton(onClick = { onAction(SplicerAction.ToggleSystemOverlay(!state.systemOverlayActive)) }) {
                Icon(
                    imageVector = Icons.Rounded.Layers,
                    contentDescription = "Floating Window",
                    tint = if (state.systemOverlayActive) pal.cyan else pal.textMuted,
                    modifier = Modifier.size(21.dp)
                )
            }
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "More", tint = pal.textPrimary)
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text("Quick-Start Guide") },
                        onClick = {
                            menuExpanded = false
                            onAction(SplicerAction.OpenOnboardingGuide)
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Theme: ${state.themeMode.label}") },
                        onClick = {
                            menuExpanded = false
                            onAction(SplicerAction.CycleThemeMode)
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Refresh Status") },
                        onClick = {
                            menuExpanded = false
                            onAction(SplicerAction.RefreshTelemetry)
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(if (state.neutralLauncherAlias) "Launcher Icon: SysNotes" else "Launcher Icon: Default") },
                        onClick = {
                            menuExpanded = false
                            onAction(SplicerAction.ToggleNeutralLauncherAlias(!state.neutralLauncherAlias))
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Wipe Temp & Logs") },
                        onClick = {
                            menuExpanded = false
                            onAction(SplicerAction.WipeTempAndLogs)
                        }
                    )
                }
            }
        }
    )
}

@Composable
fun SplicerCapsuleNavBar(
    selectedIndex: Int,
    onSelect: (Int) -> Unit
) {
    val pal = SplicerColors
    Column {
        FlatDivider()
        NavigationBar(
            containerColor = pal.surface,
            tonalElevation = 0.dp
        ) {
            SplicerDestinations.forEachIndexed { idx, dest ->
                val selected = idx == selectedIndex
                NavigationBarItem(
                    selected = selected,
                    onClick = { onSelect(idx) },
                    icon = { Icon(dest.icon, contentDescription = dest.label, modifier = Modifier.size(21.dp)) },
                    label = {
                        Text(
                            text = dest.label,
                            fontSize = 11.5.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = pal.cyan,
                        selectedTextColor = pal.cyan,
                        indicatorColor = pal.cyan.copy(alpha = 0.14f),
                        unselectedIconColor = pal.textMuted,
                        unselectedTextColor = pal.textMuted
                    )
                )
            }
        }
    }
}

@Composable
fun SplicerNavRail(
    selectedIndex: Int,
    onSelect: (Int) -> Unit
) {
    val pal = SplicerColors
    NavigationRail(
        containerColor = pal.surface,
        modifier = Modifier.fillMaxHeight()
    ) {
        SplicerDestinations.forEachIndexed { idx, dest ->
            NavigationRailItem(
                selected = selectedIndex == idx,
                onClick = { onSelect(idx) },
                icon = { Icon(dest.icon, contentDescription = dest.label) },
                label = { Text(dest.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                colors = NavigationRailItemDefaults.colors(
                    selectedIconColor = pal.cyan,
                    selectedTextColor = pal.cyan,
                    indicatorColor = pal.cyan.copy(alpha = 0.14f),
                    unselectedIconColor = pal.textMuted,
                    unselectedTextColor = pal.textMuted
                )
            )
        }
    }
}
