package dev.splicer.josjis.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.DataObject
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.splicer.josjis.ui.theme.SplicerColors

private data class OnboardingStepSpec(
    val title: String,
    val icon: ImageVector,
    val body: String,
    val ctaLabel: String,
    val targetTab: Int,
    val openFramework: Boolean
)

private val onboardingSteps = listOf(
    OnboardingStepSpec(
        title = "1. Pilih Runtime",
        icon = Icons.Rounded.Memory,
        body = "Gunakan FridaMod / FridaServer (:27042) atau FridaInject (injeksi langsung di HP) jika perangkat Root. Untuk Non-Root, gunakan FridaGadget (.so) atau perintah ADB, atau uji logika langsung di Local Sandbox.",
        ctaLabel = "Buka Framework Runtime",
        targetTab = 0,
        openFramework = true
    ),
    OnboardingStepSpec(
        title = "2. Siapkan Skrip .js",
        icon = Icons.Rounded.Terminal,
        body = "Di tab Scripts, tekan + untuk buat file baru, ikon tautan untuk paste link download .js (GitHub raw/blob/Gist), atau ikon folder untuk impor dari penyimpanan. Ketuk file untuk masuk Editor, cek Static Audit, lalu tekan Test.",
        ctaLabel = "Buka Tab Scripts",
        targetTab = 2,
        openFramework = false
    ),
    OnboardingStepSpec(
        title = "3. Ikat ke Target APK",
        icon = Icons.Rounded.Apps,
        body = "Di tab Apps, pilih aplikasi target untuk mengikat beberapa skrip .js sekaligus dan mengatur urutan jalannya. Tekan New .js for App untuk membuat template otomatis sesuai engine APK (Unity IL2CPP, Unreal, Flutter, Native .so, Java).",
        ctaLabel = "Buka Tab Apps",
        targetTab = 1,
        openFramework = false
    ),
    OnboardingStepSpec(
        title = "4. Tools, HUD & MCP",
        icon = Icons.Rounded.DataObject,
        body = "Gunakan Tools untuk membedah header, simbol, string ELF64/32, dan AOB scan. Aktifkan ikon Floating Window di kanan atas untuk overlay log & moddraw di atas layar, atau nyalakan Loopback MCP (:27182) di tab Logs.",
        ctaLabel = "Buka Tab Tools",
        targetTab = 3,
        openFramework = false
    )
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnboardingGuideDialog(
    abi: String,
    suFound: Boolean,
    shizukuReady: Boolean,
    onSkipOrDone: () -> Unit,
    onJumpToFeature: (tabIndex: Int, openFramework: Boolean) -> Unit
) {
    val pal = SplicerColors
    var step by rememberSaveable { mutableIntStateOf(0) }
    val current = onboardingSteps[step.coerceIn(0, onboardingSteps.lastIndex)]

    AlertDialog(
        onDismissRequest = onSkipOrDone,
        containerColor = pal.surface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = current.icon,
                    contentDescription = null,
                    tint = pal.cyan,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = current.title,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = pal.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                StatusChip(text = "${step + 1} / 4", color = pal.cyan)
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    onboardingSteps.indices.forEach { i ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(if (i <= step) pal.cyan else pal.border)
                        )
                    }
                }

                if (step == 0) {
                    val tierLabel = when {
                        suFound -> "ROOT SU READY"
                        shizukuReady -> "SHIZUKU READY"
                        else -> "NON-ROOT (GADGET / ADB)"
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StatusChip(text = "ABI: ${abi.ifBlank { "arm64-v8a" }}", color = pal.cyan)
                        StatusChip(text = tierLabel, color = if (suFound) pal.green else pal.amber)
                    }
                }

                Text(
                    text = current.body,
                    style = MaterialTheme.typography.bodyMedium,
                    lineHeight = 20.sp,
                    color = pal.textPrimary
                )

                SplicerOutlineButton(
                    text = current.ctaLabel,
                    accent = pal.cyan,
                    onClick = { onJumpToFeature(current.targetTab, current.openFramework) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            if (step < onboardingSteps.lastIndex) {
                TextButton(onClick = { step++ }) {
                    Text("Lanjut", color = pal.cyan)
                }
            } else {
                TextButton(onClick = onSkipOrDone) {
                    Text("Mulai", color = pal.cyan)
                }
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onSkipOrDone) {
                    Text("Lewati", color = pal.textMuted)
                }
                if (step > 0) {
                    TextButton(onClick = { step-- }) {
                        Text("Kembali", color = pal.textPrimary)
                    }
                }
            }
        }
    )
}
