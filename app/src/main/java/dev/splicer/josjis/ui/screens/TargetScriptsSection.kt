package dev.splicer.josjis.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.splicer.josjis.domain.HookScriptAnalyzer
import dev.splicer.josjis.domain.SavedScriptItem
import dev.splicer.josjis.domain.ScriptBindingSnapshot
import dev.splicer.josjis.ui.SplicerAction
import dev.splicer.josjis.ui.components.AdaptiveActionRow
import dev.splicer.josjis.ui.components.FlatDivider
import dev.splicer.josjis.ui.components.SplicerDangerButton
import dev.splicer.josjis.ui.components.SplicerOutlineButton
import dev.splicer.josjis.ui.components.SplicerPrimaryButton
import dev.splicer.josjis.ui.components.StatusChip
import dev.splicer.josjis.ui.theme.SplicerColors

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun TargetScriptsSection(
    packageName: String,
    allScripts: List<SavedScriptItem>,
    bindings: ScriptBindingSnapshot,
    activePort: Int = 27042,
    canExecRoot: Boolean = false,
    execLabel: String = "su",
    fridaInjectInstalled: Boolean = false,
    isInjectingThisApp: Boolean = false,
    lastBundlePath: String = "",
    onAction: (SplicerAction) -> Unit
) {
    val pal = SplicerColors
    val clipboard = LocalClipboardManager.current
    val directIds = bindings.directScriptsForPackage(packageName)
    val globalIds = bindings.globalScripts
    val effectiveIds = bindings.effectiveScriptIds(packageName)
    val byId = allScripts.associateBy { it.id }

    val orderedScripts = buildList {
        directIds.mapNotNull { byId[it] }.forEach { add(it) }
        allScripts.filter { it.id !in directIds }.forEach { add(it) }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "Hooked .js Scripts (${effectiveIds.size} active)",
            fontSize = 14.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = pal.textPrimary
        )
        Spacer(modifier = Modifier.height(6.dp))
        FlatDivider()

        if (globalIds.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                globalIds.forEach { gid ->
                    StatusChip(text = "GLOBAL: $gid.js", color = pal.cyan)
                }
            }
        }

        if (orderedScripts.isEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "No saved .js scripts yet. Tap 'New .js for App' below or import files in Scripts.",
                style = MaterialTheme.typography.bodyMedium,
                color = pal.textMuted
            )
            return
        }

        orderedScripts.forEachIndexed { idx, script ->
            val directIdx = directIds.indexOf(script.id)
            val isDirect = directIdx >= 0
            val isGlobal = script.id in globalIds
            val audit = HookScriptAnalyzer.analyze(script.code)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .clickable { onAction(SplicerAction.ToggleAppScriptBinding(packageName, script.id)) }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
                    Checkbox(
                        checked = isDirect,
                        onCheckedChange = { onAction(SplicerAction.ToggleAppScriptBinding(packageName, script.id)) }
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f).padding(end = 4.dp)) {
                    val prefix = if (isDirect) "#${directIdx + 1} " else ""
                    Text(
                        text = "$prefix${script.id}.js",
                        fontWeight = FontWeight.Medium,
                        fontSize = 13.sp,
                        color = if (isDirect || isGlobal) pal.cyan else pal.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val note = buildString {
                        append("Audit ${audit.score}/100")
                        if (isGlobal) append(" · Global")
                    }
                    Text(
                        text = note,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = if (audit.isClean) pal.textMuted else pal.amber,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (isDirect && directIds.size > 1) {
                    IconButton(
                        onClick = { onAction(SplicerAction.MoveAppScriptOrder(packageName, script.id, -1)) },
                        enabled = directIdx > 0,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move up", tint = pal.textMuted, modifier = Modifier.size(16.dp))
                    }
                    IconButton(
                        onClick = { onAction(SplicerAction.MoveAppScriptOrder(packageName, script.id, 1)) },
                        enabled = directIdx < directIds.lastIndex,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move down", tint = pal.textMuted, modifier = Modifier.size(16.dp))
                    }
                }
            }
            if (idx < orderedScripts.lastIndex) FlatDivider()
        }

        Spacer(modifier = Modifier.height(10.dp))
        AdaptiveActionRow(
            first = { mod ->
                SplicerPrimaryButton(
                    text = "Run ${effectiveIds.size} .js Sandbox",
                    icon = Icons.Rounded.PlayArrow,
                    enabled = effectiveIds.isNotEmpty(),
                    onClick = { onAction(SplicerAction.RunTargetMultiScriptsInSandbox(packageName)) },
                    modifier = mod
                )
            },
            second = { mod ->
                SplicerOutlineButton(
                    text = "Export Bundle",
                    icon = Icons.Rounded.IosShare,
                    accent = pal.cyan,
                    enabled = effectiveIds.isNotEmpty(),
                    onClick = { onAction(SplicerAction.ExportTargetMultiBundle(packageName)) },
                    modifier = mod
                )
            }
        )
        if (effectiveIds.isNotEmpty()) {
            val safePkg = packageName.lowercase().replace(Regex("[^a-z0-9._-]+"), "_").take(50).ifEmpty { "target" }
            val bundleRef = lastBundlePath.ifBlank { "${safePkg}_bundle.js" }
            val fridaCli = "frida -H 127.0.0.1:$activePort -f $packageName -l $bundleRef"
            val injectCli = "adb shell \"/data/local/tmp/rt_inject_cli -f $packageName -s /data/local/tmp/ws_${safePkg}_bundle.js\""
            Spacer(modifier = Modifier.height(8.dp))
            when {
                isInjectingThisApp -> AdaptiveActionRow(
                    first = { mod ->
                        SplicerOutlineButton(
                            text = "Copy Frida CLI (:$activePort)",
                            icon = Icons.Rounded.ContentCopy,
                            accent = pal.green,
                            onClick = { clipboard.setText(AnnotatedString(fridaCli)) },
                            modifier = mod
                        )
                    },
                    second = { mod ->
                        SplicerDangerButton(
                            text = "Stop Live Inject",
                            icon = Icons.Rounded.Stop,
                            onClick = { onAction(SplicerAction.StopOnDeviceInjection) },
                            modifier = mod
                        )
                    }
                )
                canExecRoot && fridaInjectInstalled -> AdaptiveActionRow(
                    first = { mod ->
                        SplicerOutlineButton(
                            text = "Inject Live ($execLabel)",
                            icon = Icons.Rounded.PlayArrow,
                            accent = pal.green,
                            onClick = { onAction(SplicerAction.InjectTargetOnDevice(packageName)) },
                            modifier = mod
                        )
                    },
                    second = { mod ->
                        SplicerOutlineButton(
                            text = "Copy Frida CLI (:$activePort)",
                            icon = Icons.Rounded.ContentCopy,
                            accent = pal.cyan,
                            onClick = { clipboard.setText(AnnotatedString(fridaCli)) },
                            modifier = mod
                        )
                    }
                )
                fridaInjectInstalled -> AdaptiveActionRow(
                    first = { mod ->
                        SplicerOutlineButton(
                            text = "Copy Frida CLI (:$activePort)",
                            icon = Icons.Rounded.ContentCopy,
                            accent = pal.green,
                            onClick = { clipboard.setText(AnnotatedString(fridaCli)) },
                            modifier = mod
                        )
                    },
                    second = { mod ->
                        SplicerOutlineButton(
                            text = "Copy Inject CLI",
                            icon = Icons.Rounded.ContentCopy,
                            accent = pal.cyan,
                            onClick = { clipboard.setText(AnnotatedString(injectCli)) },
                            modifier = mod
                        )
                    }
                )
                else -> SplicerOutlineButton(
                    text = "Copy Frida CLI (:$activePort)",
                    icon = Icons.Rounded.ContentCopy,
                    accent = pal.green,
                    onClick = { clipboard.setText(AnnotatedString(fridaCli)) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
