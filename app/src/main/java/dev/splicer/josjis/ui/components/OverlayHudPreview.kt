package dev.splicer.josjis.ui.components

import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.splicer.josjis.domain.OverlayFrameState
import dev.splicer.josjis.ui.theme.SplicerColors

@Composable
fun OverlayHudPreview(
    frame: OverlayFrameState,
    modifier: Modifier = Modifier
) {
    val pal = SplicerColors
    val density = LocalDensity.current
    val tagTextPx = with(density) { 13.sp.toPx() }
    val tagPadPx = with(density) { 7.dp.toPx() }
    val tagStrokePx = with(density) { 1.dp.toPx() }
    val textBgArgb = pal.chassis.copy(alpha = 0.88f).toArgb()
    val textFgArgb = pal.textPrimary.toArgb()

    val tagPaint = remember(tagTextPx, textFgArgb) {
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textFgArgb
            textSize = tagTextPx
            typeface = Typeface.DEFAULT_BOLD
        }
    }
    val boxPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL } }
    val borderPaint = remember(tagStrokePx) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = tagStrokePx
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(pal.codeBg)
            .border(1.dp, pal.border, RoundedCornerShape(12.dp))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(176.dp)
                .clipToBounds()
        ) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val step = 28.dp.toPx()
                var x = step
                while (x < size.width) {
                    drawLine(pal.gridLine, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                    x += step
                }
                var y = step
                while (y < size.height) {
                    drawLine(pal.gridLine, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                    y += step
                }

                val sx = size.width / 1000f
                val sy = size.height / 1000f
                val sMin = minOf(sx, sy)
                val strokeW = 2.2.dp.toPx()

                frame.primitives.forEach { p ->
                    val col = parseHexColor(p.color, pal.cyan)
                    when (p.kind.lowercase()) {
                        "rect" -> {
                            val lx = p.x * sx
                            val ty = p.y * sy
                            val rw = ((p.x2 - p.x) * sx).coerceAtLeast(18.dp.toPx())
                            val rh = ((p.y2 - p.y) * sy).coerceAtLeast(18.dp.toPx())
                            drawRect(color = col.copy(alpha = 0.12f), topLeft = Offset(lx, ty), size = Size(rw, rh))
                            drawRect(color = col, topLeft = Offset(lx, ty), size = Size(rw, rh), style = Stroke(width = strokeW))
                            if (p.label.isNotBlank()) {
                                val ly = (ty - 6.dp.toPx()).coerceAtLeast(22.dp.toPx())
                                drawHudPill(drawContext.canvas.nativeCanvas, p.label, lx, ly, col.toArgb(), textBgArgb, tagPadPx, tagPaint, boxPaint, borderPaint)
                            }
                        }
                        "line" -> drawLine(col, Offset(p.x * sx, p.y * sy), Offset(p.x2 * sx, p.y2 * sy), strokeWidth = strokeW)
                        "circle" -> drawCircle(col, radius = (p.radius * sMin).coerceAtLeast(10.dp.toPx()), center = Offset(p.x * sx, p.y * sy), style = Stroke(width = strokeW))
                        "crosshair" -> {
                            val cx = p.x * sx
                            val cy = p.y * sy
                            val r = (p.radius * sMin).coerceAtLeast(12.dp.toPx())
                            drawLine(col, Offset(cx - r, cy), Offset(cx + r, cy), strokeWidth = strokeW)
                            drawLine(col, Offset(cx, cy - r), Offset(cx, cy + r), strokeWidth = strokeW)
                        }
                        "text" -> if (p.label.isNotBlank()) {
                            drawHudPill(drawContext.canvas.nativeCanvas, p.label, p.x * sx, (p.y * sy).coerceAtLeast(24.dp.toPx()), col.toArgb(), textBgArgb, tagPadPx, tagPaint, boxPaint, borderPaint)
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(pal.elevated)
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            val labels = frame.primitives.mapNotNull { it.label.takeIf { s -> s.isNotBlank() } }.distinct()
            Text(
                text = if (frame.primitives.isEmpty()) {
                    "OverlayFrameQueue idle · seq #${frame.frameSeq}"
                } else {
                    "Frame #${frame.frameSeq} · ${frame.primitives.size} prim(s) · ${labels.joinToString(" | ")}"
                },
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                color = if (frame.primitives.isEmpty()) pal.textMuted else pal.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun drawHudPill(
    canvas: android.graphics.Canvas,
    text: String,
    x: Float,
    baselineY: Float,
    borderArgb: Int,
    bgArgb: Int,
    padX: Float,
    textPaint: TextPaint,
    fillPaint: Paint,
    strokePaint: Paint
) {
    val maxW = (canvas.width * 0.52f).coerceAtLeast(110f)
    val label = TextUtils.ellipsize(text, textPaint, maxW, TextUtils.TruncateAt.END).toString()
    val tw = textPaint.measureText(label)
    val fm = textPaint.fontMetrics
    val clampedX = x.coerceIn(6f, (canvas.width - tw - padX * 2f - 8f).coerceAtLeast(6f))
    val rect = RectF(clampedX, baselineY + fm.top - 4f, clampedX + tw + padX * 2f, baselineY + fm.bottom + 4f)
    fillPaint.color = bgArgb
    canvas.drawRoundRect(rect, 10f, 10f, fillPaint)
    strokePaint.color = borderArgb
    canvas.drawRoundRect(rect, 10f, 10f, strokePaint)
    canvas.drawText(label, clampedX + padX, baselineY, textPaint)
}

private fun parseHexColor(hex: String, fallback: Color): Color {
    val clean = hex.removePrefix("#")
    val parsed = clean.toLongOrNull(16) ?: return fallback
    return when (clean.length) {
        6 -> Color(((0xFFL shl 24) or parsed).toInt())
        8 -> Color(parsed.toInt())
        else -> fallback
    }
}
