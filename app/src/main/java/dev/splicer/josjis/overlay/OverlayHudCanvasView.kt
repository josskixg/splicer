package dev.splicer.josjis.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import dev.splicer.josjis.domain.OverlayFrameState

internal class HudVectorCanvasView(
    context: Context,
    private val density: Float
) : View(context) {

    private var frame = OverlayFrameState()
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(26, 255, 255, 255)
        strokeWidth = 1f * density
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.2f * density
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(240, 244, 250)
        textSize = 13.5f * density
        typeface = Typeface.DEFAULT_BOLD
    }

    fun updateFrame(next: OverlayFrameState) {
        if (next != frame) {
            frame = next
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat().coerceAtLeast(1f)
        val h = height.toFloat().coerceAtLeast(1f)
        val step = 28f * density
        var x = step
        while (x < w) {
            canvas.drawLine(x, 0f, x, h, gridPaint)
            x += step
        }
        var y = step
        while (y < h) {
            canvas.drawLine(0f, y, w, y, gridPaint)
            y += step
        }

        val sx = w / 1000f
        val sy = h / 1000f
        val scaleR = minOf(sx, sy)
        frame.primitives.forEach { p ->
            val col = runCatching { Color.parseColor(p.color) }.getOrDefault(Color.rgb(106, 164, 214))
            strokePaint.color = col
            when (p.kind.lowercase()) {
                "rect" -> {
                    val left = p.x * sx
                    val top = p.y * sy
                    val right = p.x2 * sx
                    val bottom = p.y2 * sy
                    fillPaint.color = Color.argb(30, Color.red(col), Color.green(col), Color.blue(col))
                    canvas.drawRect(left, top, right, bottom, fillPaint)
                    canvas.drawRect(left, top, right, bottom, strokePaint)
                    if (p.label.isNotBlank()) {
                        drawTagPill(canvas, p.label, left, (top - 6f * density).coerceAtLeast(18f * density), col)
                    }
                }
                "line" -> canvas.drawLine(p.x * sx, p.y * sy, p.x2 * sx, p.y2 * sy, strokePaint)
                "circle" -> canvas.drawCircle(p.x * sx, p.y * sy, (p.radius * scaleR).coerceAtLeast(10f * density), strokePaint)
                "crosshair" -> {
                    val cx = p.x * sx
                    val cy = p.y * sy
                    val r = (p.radius * scaleR).coerceAtLeast(12f * density)
                    canvas.drawLine(cx - r, cy, cx + r, cy, strokePaint)
                    canvas.drawLine(cx, cy - r, cx, cy + r, strokePaint)
                }
                "text" -> if (p.label.isNotBlank()) drawTagPill(canvas, p.label, p.x * sx, p.y * sy, col)
            }
        }
    }

    private fun drawTagPill(canvas: Canvas, text: String, x: Float, baselineY: Float, borderCol: Int) {
        val maxW = (canvas.width * 0.52f).coerceAtLeast(110f)
        val clipped = TextUtils.ellipsize(text, labelPaint, maxW, TextUtils.TruncateAt.END).toString()
        val tw = labelPaint.measureText(clipped)
        val padX = 7f * density
        val fm = labelPaint.fontMetrics
        val clampedX = x.coerceIn(4f * density, (canvas.width - tw - padX * 2f - 4f * density).coerceAtLeast(4f * density))
        val rect = RectF(clampedX, baselineY + fm.top - 3f * density, clampedX + tw + padX * 2f, baselineY + fm.bottom + 3f * density)
        fillPaint.color = Color.argb(215, 16, 20, 26)
        canvas.drawRoundRect(rect, 6f * density, 6f * density, fillPaint)
        strokePaint.color = borderCol
        strokePaint.strokeWidth = 1f * density
        canvas.drawRoundRect(rect, 6f * density, 6f * density, strokePaint)
        strokePaint.strokeWidth = 2.2f * density
        canvas.drawText(clipped, clampedX + padX, baselineY, labelPaint)
    }
}
