package org.evoionosp.abstrak.presentation.testing
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.unit.toSize
import kotlin.math.abs
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

/**
 * Asserts the node shows whole in its window (its own, for a sheet or a dialog): it lies inside the window and nothing
 * clips it. A short window stands for the space a keyboard leaves.
 */
fun SemanticsNodeInteraction.assertShowsWhole(what: String) {
    val node = fetchSemanticsNode()
    val bounds = Rect(node.positionInRoot, node.size.toSize())
    val window =
        node.layoutInfo.coordinates
            .findRootCoordinates()
            .size
    assertTrue(
        "$what lies inside its window, $window: $bounds",
        bounds.left >= -EPSILON && bounds.top >= -EPSILON && bounds.right <= window.width + EPSILON &&
            bounds.bottom <= window.height + EPSILON,
    )
    val shown = node.boundsInRoot
    assertTrue(
        "$what shows whole, $bounds, not clipped to $shown",
        listOf(bounds.left - shown.left, bounds.top - shown.top, bounds.right - shown.right, bounds.bottom - shown.bottom)
            .all { abs(it) <= EPSILON },
    )
}

/**
 * Asserts a label shows whole: it shows whole in its window ([assertShowsWhole]), and its text fits it, without an
 * ellipsis, wrapping only between words. Find the label in the unmerged tree.
 */
fun SemanticsNodeInteraction.assertLabelShowsWhole(what: String) {
    assertShowsWhole(what)
    val node = fetchSemanticsNode()
    val layout = textLayout()
    val lastLine = layout.lineCount - 1
    val text = layout.layoutInput.text.text
    assertFalse("$what ends in an ellipsis", layout.isLineEllipsized(lastLine))
    assertTrue(
        "$what's ${layout.lineCount} lines fit its ${node.size.height} px",
        layout.getLineBottom(lastLine) <= node.size.height + EPSILON,
    )
    (0 until lastLine).forEach { line ->
        val end = layout.getLineEnd(line)
        assertTrue("$what wraps inside a word: \"$text\" at $end", text[end - 1].isWhitespace() || text[end].isWhitespace())
    }
}

private const val EPSILON = 0.5f
