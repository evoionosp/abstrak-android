package org.evoionosp.abstrak.presentation.settings.components
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/** Draw it in a box [SelectionRingDefaults.Inset] larger than the selected option on every side. */
internal fun DrawScope.drawSelectionRing(
    progress: Float,
    color: Color,
) {
    if (progress <= 0f) return
    val stroke = SelectionRingDefaults.Width.toPx()
    val scale = RING_START_SCALE + (1f - RING_START_SCALE) * progress
    drawCircle(
        color = color.copy(alpha = color.alpha * progress),
        radius = (size.minDimension - stroke) / 2f * scale,
        style = Stroke(width = stroke),
    )
}

private const val RING_START_SCALE = 0.9f

internal object SelectionRingDefaults {
    val Width = 3.dp
    val Gap = 3.dp

    /** How far the ring reaches past the option on each side. */
    val Inset = Width + Gap
}
