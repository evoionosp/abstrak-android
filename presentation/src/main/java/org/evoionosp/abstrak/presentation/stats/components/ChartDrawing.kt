package org.evoionosp.abstrak.presentation.stats.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.LayoutDirection

/** Draws a chart laid out from left to right, or its mirror image where the layout goes from right to left. */
internal fun DrawScope.drawFromStart(chart: DrawScope.() -> Unit) {
    if (layoutDirection == LayoutDirection.Rtl) scale(scaleX = -1f, scaleY = 1f, block = chart) else chart()
}

/** [text] in such a chart, readable in both directions. */
internal fun DrawScope.drawTextFromStart(
    text: TextLayoutResult,
    topLeft: Offset,
) {
    val left = if (layoutDirection == LayoutDirection.Rtl) size.width - topLeft.x - text.size.width else topLeft.x
    drawText(text, topLeft = Offset(left, topLeft.y))
}
