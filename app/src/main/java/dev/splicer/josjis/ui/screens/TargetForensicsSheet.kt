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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.splicer.josjis.domain.ApkForensicsReport
import dev.splicer.josjis.domain.SavedScriptItem
import dev.splicer.josjis.domain.ScriptBindingSnapshot
import dev.splicer.josjis.ui.SplicerAction
import dev.splicer.josjis.ui.components.AdaptiveActionRow
import dev.splicer.josjis.ui.components.KeyValueRow
import dev.splicer.josjis.ui.components.SectionCard
import dev.splicer.josjis.ui.components.SplicerDangerButton
import dev.splicer.josjis.ui.components.SplicerOutlineButton
import dev.splicer.josjis.ui.components.SplicerPrimaryButton
import dev.splicer.josjis.ui.components.StatusChip
import dev.splicer.josjis.ui.theme.SplicerColors

/**
 * Target app sheet prioritizing Enable Scope + multi-.js script binding, with collapsible APK forensics.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TargetForensicsSheet(
    report: ApkForensicsReport,
    isArmed: Boolean = false,
    canExecRoot: Boolean = false,
    canExecShell: Boolean = false,
    execLabel: String = "su",
    fridaInjectInstalled: Boolean = false,
    isInjectingThisApp: Boolean = false,
    activePort: Int = 27042,
    lastBundlePath: String = "",
    allScripts: List<SavedScriptItem> = emptyList(),
    bindings: ScriptBindingSnapshot = ScriptBindingSnapshot(),
    onAction: (SplicerAction) -> Unit
) {
    val pal = SplicerColors
    val clipboard = LocalClipboardManager.current
    var forensicsExpanded by rememberSaveable(report.packageName) { mutableStateOf(false) }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = { onAction(SplicerAction.CloseTargetForensics) },
        sheetState = sheetState,
        containerColor = pal.surface,
        contentColor = pal.textPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = report.packageName,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = pal.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${report.detectedEngine} · v${report.versionName} · targetSdk ${report.targetSdk}",
                        style = MaterialTheme.typography.labelMedium,
                        color = pal.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Switch(
                    checked = isArmed,
                    onCheckedChange = { onAction(SplicerAction.ToggleTargetArmed(report.packageName)) }
                )
            }

            TargetScriptsSection(
                packageName = report.packageName,
                allScripts = allScripts,
                bindings = bindings,
                activePort = activePort,
                canExecRoot = canExecRoot,
                execLabel = execLabel,
                fridaInjectInstalled = fridaInjectInstalled,
                isInjectingThisApp = isInjectingThisApp,
                lastBundlePath = lastBundlePath,
                onAction = onAction
            )

            AdaptiveActionRow(
                first = { mod ->
                    SplicerPrimaryButton(
                        text = "Launch App",
                        icon = Icons.Rounded.PlayArrow,
                        onClick = { onAction(SplicerAction.LaunchTargetApp(report.packageName)) },
                        modifier = mod
                    )
                },
                second = { mod ->
                    SplicerOutlineButton(
                        text = "New .js for App",
                        icon = Icons.Rounded.Code,
                        accent = pal.cyan,
                        onClick = { onAction(SplicerAction.CreateEngineScriptForTarget(report)) },
                        modifier = mod
                    )
                }
            )

            AdaptiveActionRow(
                first = { mod ->
                    SplicerOutlineButton(
                        text = "Android App Info",
                        onClick = { onAction(SplicerAction.OpenTargetAppInfo(report.packageName)) },
                        modifier = mod
                    )
                },
                second = { mod ->
                    if (canExecShell) {
                        SplicerDangerButton(
                            text = "Force Stop ($execLabel)",
                            onClick = { onAction(SplicerAction.ForceStopTargetApp(report.packageName)) },
                            modifier = mod
                        )
                    } else {
                        val stopCli = "adb shell am force-stop ${report.packageName}"
                        SplicerOutlineButton(
                            text = "Copy Force-Stop CLI",
                            accent = pal.amber,
                            onClick = { clipboard.setText(AnnotatedString(stopCli)) },
                            modifier = mod
                        )
                    }
                }
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(pal.elevated.copy(alpha = 0.55f))
                    .border(1.dp, pal.border, RoundedCornerShape(12.dp))
                    .clickable { forensicsExpanded = !forensicsExpanded }
                    .padding(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (forensicsExpanded) "▾ APK Forensics & Native .so (${report.nativeLibs.size})"
                        else "▸ APK Forensics & Native .so (${report.nativeLibs.size})",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        color = pal.textPrimary
                    )
                    StatusChip(report.detectedEngine, pal.amber)
                }
                if (forensicsExpanded) {
                    Spacer(modifier = Modifier.height(8.dp))
                    KeyValueRow("Cert SHA-256", report.certSha256.ifBlank { "-" })
                    KeyValueRow("IL2CPP / DEX", "${report.il2cppMetadataStatus} · ${report.dexCount} DEX")
                    KeyValueRow("APK Size", "${report.apkSizeBytes / 1024} KB · ${report.abis.joinToString(", ").ifBlank { "-" }}")
                    Spacer(modifier = Modifier.height(6.dp))
                    if (report.nativeLibs.isEmpty()) {
                        Text(
                            text = "No embedded .so inside base.apk (pure DEX or split APK).",
                            style = MaterialTheme.typography.bodyMedium,
                            color = pal.textMuted
                        )
                    } else {
                        SectionCard(title = "Tap any .so to open ELF Dissector") {
                            report.nativeLibs.take(18).forEach { lib ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { onAction(SplicerAction.AnalyzeApkNativeLib(report.packageName, lib)) }
                                        .padding(vertical = 6.dp, horizontal = 4.dp)
                                ) {
                                    Text(
                                        text = "${lib.abi}/${lib.name}",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 12.sp,
                                        color = pal.cyan,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("${lib.uncompressedSize / 1024} KB", fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = pal.textMuted)
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
