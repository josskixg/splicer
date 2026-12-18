package dev.splicer.josjis.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.splicer.josjis.domain.SplicerLogHub
import dev.splicer.josjis.ui.SplicerAction
import dev.splicer.josjis.ui.SplicerUiState
import dev.splicer.josjis.ui.components.CodeSurface
import dev.splicer.josjis.ui.components.SectionCard
import dev.splicer.josjis.ui.components.SegmentedTabStrip
import dev.splicer.josjis.ui.components.SplicerOutlineButton
import dev.splicer.josjis.ui.components.SplicerPrimaryButton
import dev.splicer.josjis.ui.components.TelemetryStrip
import dev.splicer.josjis.ui.theme.SplicerColors

private val mcpToolGroups = listOf(
    "Core & Splice" to listOf("splicer_status", "splicer_list_maps", "splicer_aob_scan", "splicer_self_splice", "splicer_splice_ledger"),
    "ELF64 & Hex" to listOf("splicer_analyze_elf", "splicer_elf_symbols", "splicer_elf_strings", "splicer_hex_dump"),
    "Daemon & Process" to listOf("splicer_daemon_status", "splicer_list_processes", "splicer_daemon_watch", "splicer_daemon_log"),
    "Hook Bus & HUD" to listOf("splicer_hook_bus_state", "splicer_hook_bus_attach", "splicer_hook_bus_clear", "splicer_overlay_frame", "splicer_overlay_clear")
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun McpSecurityScreen(
    state: SplicerUiState,
    onAction: (SplicerAction) -> Unit
) {
    val pal = SplicerColors
    val clipboard = LocalClipboardManager.current
    val mcp = state.mcpState
    val logEntries by SplicerLogHub.entries.collectAsState()
    val subTab = state.activeLogsSubTab
    val curlCmd = "adb forward tcp:${state.mcpPort} tcp:${state.mcpPort}\n" +
        "curl -s http://127.0.0.1:${state.mcpPort}/mcp -H \"Content-Type: application/json\" " +
        "-H \"X-Api-Key: ${state.mcpApiKey}\" -d '{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\",\"params\":{}}'"

    Column(modifier = Modifier.fillMaxSize()) {
        SegmentedTabStrip(
            tabs = listOf("Script Logs", "System Logs", "MCP (:27182)"),
            selectedIndex = subTab,
            onSelect = { onAction(SplicerAction.SelectLogsSubTab(it)) }
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                TelemetryStrip(
                    items = listOf(
                        Triple("LOGS", "${logEntries.size}", pal.textPrimary),
                        Triple("MCP", if (mcp.running) "LIVE" else "OFF", if (mcp.running) pal.green else pal.textMuted),
                        Triple("REQS", "${mcp.totalRequests}", pal.textPrimary),
                        Triple("401", "${mcp.rejectedAuth}", pal.textPrimary)
                    )
                )
            }

            when (subTab) {
                0 -> item { RuntimeLogsPanel(state = state, scriptOnly = true, onAction = onAction) }
                1 -> item { RuntimeLogsPanel(state = state, scriptOnly = false, onAction = onAction) }
                else -> {
                    item {
                        SectionCard(title = "Loopback MCP & API Key Vault") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        text = "127.0.0.1:${state.mcpPort}/mcp",
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (mcp.running) pal.green else pal.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "Constant-time X-Api-Key gatekeeper",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = pal.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Switch(checked = mcp.running, onCheckedChange = { onAction(SplicerAction.ToggleMcpServer(it)) })
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            CodeSurface(scrollable = true) {
                                Text(text = curlCmd, fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = pal.textPrimary)
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SplicerOutlineButton(
                                    text = "Copy curl",
                                    onClick = { clipboard.setText(AnnotatedString(curlCmd)) },
                                    accent = pal.cyan,
                                    modifier = Modifier.weight(1f)
                                )
                                SplicerOutlineButton(
                                    text = "Copy Key",
                                    onClick = { clipboard.setText(AnnotatedString(state.mcpApiKey)) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            SplicerOutlineButton(
                                text = "Rotate 192-bit X-Api-Key",
                                onClick = { onAction(SplicerAction.RotateMcpApiKey) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    item {
                        SplicerPrimaryButton(
                            text = "Run Local RPC -> splicer_self_splice",
                            onClick = { onAction(SplicerAction.TestLocalMcpSelfSplice) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    mcpToolGroups.forEach { (groupName, tools) ->
                        item {
                            SectionCard(title = groupName) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    tools.forEach { tool ->
                                        FilterChip(
                                            selected = false,
                                            onClick = { onAction(SplicerAction.TestLocalMcpTool(tool)) },
                                            label = { Text(tool.removePrefix("splicer_"), maxLines = 1) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (state.lastLocalRpcResponse.isNotEmpty()) {
                        item {
                            SectionCard(title = "Last Local JSON-RPC Response") {
                                CodeSurface(scrollable = true) {
                                    Text(state.lastLocalRpcResponse, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = pal.textPrimary)
                                }
                            }
                        }
                    }

                    if (mcp.logs.isNotEmpty()) {
                        item {
                            SectionCard(title = "HTTP Audit Ring-Buffer") {
                                CodeSurface(scrollable = true) {
                                    Text(mcp.logs.joinToString("\n"), fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = pal.textMuted)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
