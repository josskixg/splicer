package dev.splicer.josjis.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import dev.splicer.josjis.ui.theme.SplicerColors

/**
 * Exact 256x256 vector geometry of Splicer ("Sheared S + Center 45-deg Slash"), adaptive for Dark & Light.
 */
@Composable
fun SplicerBrandMark(modifier: Modifier = Modifier) {
    val upperColor = SplicerColors.brandUpper
    val slashColor = SplicerColors.textPrimary
    val lowerColor = SplicerColors.brandLower
    Canvas(modifier = modifier) {
        val sx = size.width / 256f
        val sy = size.height / 256f

        val upper = Path().apply {
            moveTo(74f * sx, 22f * sy)
            lineTo(202f * sx, 22f * sy)
            lineTo(168f * sx, 56f * sy)
            lineTo(88f * sx, 56f * sy)
            lineTo(78f * sx, 66f * sy)
            lineTo(78f * sx, 80f * sy)
            lineTo(144f * sx, 80f * sy)
            lineTo(110f * sx, 114f * sy)
            lineTo(66f * sx, 114f * sy)
            lineTo(44f * sx, 92f * sy)
            lineTo(44f * sx, 52f * sy)
            close()
        }
        val slash = Path().apply {
            moveTo(28f * sx, 216f * sy)
            lineTo(216f * sx, 28f * sy)
            lineTo(228f * sx, 28f * sy)
            lineTo(228f * sx, 40f * sy)
            lineTo(40f * sx, 228f * sy)
            lineTo(28f * sx, 228f * sy)
            close()
        }
        val lower = Path().apply {
            moveTo(182f * sx, 234f * sy)
            lineTo(54f * sx, 234f * sy)
            lineTo(88f * sx, 200f * sy)
            lineTo(168f * sx, 200f * sy)
            lineTo(178f * sx, 190f * sy)
            lineTo(178f * sx, 176f * sy)
            lineTo(112f * sx, 176f * sy)
            lineTo(146f * sx, 142f * sy)
            lineTo(190f * sx, 142f * sy)
            lineTo(212f * sx, 164f * sy)
            lineTo(212f * sx, 204f * sy)
            close()
        }

        drawPath(path = upper, color = upperColor)
        drawPath(path = slash, color = slashColor)
        drawPath(path = lower, color = lowerColor)
    }
}
