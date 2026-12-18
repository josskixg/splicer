package dev.splicer.josjis.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.splicer.josjis.ui.theme.SplicerColors

@Composable
fun TelemetryStrip(items: List<Triple<String, String, Color>>) {
    val pal = SplicerColors
    val fontScale = LocalConfiguration.current.fontScale
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(pal.surface)
            .padding(vertical = 10.dp)
    ) {
        val compactGrid = (maxWidth < 330.dp || fontScale > 1.15f) && items.size == 4
        if (compactGrid) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items.chunked(2).forEach { pair ->
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        pair.forEachIndexed { idx, (label, value, accent) ->
                            TelemetryCell(label, value, accent, Modifier.weight(1f))
                            if (idx == 0 && pair.size > 1) {
                                Box(modifier = Modifier.width(0.5.dp).height(24.dp).background(pal.border))
                            }
                        }
                    }
                }
            }
        } else {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                items.forEachIndexed { idx, (label, value, accent) ->
                    TelemetryCell(label, value, accent, Modifier.weight(1f))
                    if (idx < items.lastIndex) {
                        Box(modifier = Modifier.width(0.5.dp).height(24.dp).background(pal.border))
                    }
                }
            }
        }
    }
}

@Composable
private fun TelemetryCell(label: String, value: String, accent: Color, modifier: Modifier) {
    val pal = SplicerColors
    Column(
        modifier = modifier.padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = pal.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SegmentedTabStrip(
    tabs: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit
) {
    val pal = SplicerColors
    val safeIdx = selectedIndex.coerceIn(0, (tabs.size - 1).coerceAtLeast(0))
    if (tabs.size <= 3) {
        SecondaryTabRow(
            selectedTabIndex = safeIdx,
            containerColor = pal.chassis,
            contentColor = pal.cyan,
            divider = { FlatDivider() }
        ) {
            tabs.forEachIndexed { idx, title ->
                Tab(
                    selected = idx == safeIdx,
                    onClick = { onSelect(idx) },
                    selectedContentColor = pal.cyan,
                    unselectedContentColor = pal.textMuted,
                    text = {
                        Text(
                            text = title,
                            fontSize = 13.sp,
                            fontWeight = if (idx == safeIdx) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }
        }
    } else {
        SecondaryScrollableTabRow(
            selectedTabIndex = safeIdx,
            edgePadding = 16.dp,
            containerColor = pal.chassis,
            contentColor = pal.cyan,
            divider = { FlatDivider() }
        ) {
            tabs.forEachIndexed { idx, title ->
                Tab(
                    selected = idx == safeIdx,
                    onClick = { onSelect(idx) },
                    selectedContentColor = pal.cyan,
                    unselectedContentColor = pal.textMuted,
                    text = {
                        Text(
                            text = title,
                            fontSize = 13.sp,
                            fontWeight = if (idx == safeIdx) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                )
            }
        }
    }
}
