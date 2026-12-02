package org.evoionosp.abstrak.presentation.testing
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

/** A node that scrolls horizontally: a lazy row, or a row with horizontalScroll. */
val isHorizontallyScrollable = SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange)

/** A horizontally scrolling row's height, and the top of what comes below it, at one scroll position. */
data class RowLayout(
    val rowHeight: Dp,
    val nextTop: Dp?,
)

/**
 * Scrolls [row] from where it is to its end, [stepPx] at a time, and fails if its height, or the top of [next]
 * below it, ever changes on the way.
 */
fun ComposeTestRule.assertSteadyWhileScrolling(
    row: () -> SemanticsNodeInteraction,
    next: (() -> SemanticsNodeInteraction)? = null,
    stepPx: Float = 120f,
) {
    val layouts = layoutsWhileScrolling(row, next, stepPx)
    assertTrue("The row didn't scroll", layouts.size > 2)
    val first = layouts.first()
    val moved =
        layouts.filter { layout ->
            abs((layout.rowHeight - first.rowHeight).value) > TOLERANCE.value ||
                (layout.nextTop != null && abs((layout.nextTop - first.nextTop!!).value) > TOLERANCE.value)
        }
    assertTrue("The row changed as it scrolled, from $first to ${moved.distinct()}", moved.isEmpty())
}

private fun ComposeTestRule.layoutsWhileScrolling(
    row: () -> SemanticsNodeInteraction,
    next: (() -> SemanticsNodeInteraction)?,
    stepPx: Float,
): List<RowLayout> {
    val layouts = mutableListOf<RowLayout>()

    fun record() {
        layouts +=
            RowLayout(
                rowHeight = row().getUnclippedBoundsInRoot().height,
                nextTop = next?.invoke()?.getUnclippedBoundsInRoot()?.top,
            )
    }
    record()
    var position = Float.NaN
    repeat(MAX_STEPS) {
        val now =
            row()
                .fetchSemanticsNode()
                .config[SemanticsProperties.HorizontalScrollAxisRange]
                .value()
        if (now == position) return layouts
        position = now
        row().performSemanticsAction(SemanticsActions.ScrollBy) { it(stepPx, 0f) }
        waitForIdle()
        record()
    }
    return layouts
}

/** A horizontally scrolling row's scroll position, 0 at its start. */
fun SemanticsNodeInteraction.horizontalScroll(): Float = fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange].value()

/** The layout of a text node. */
fun SemanticsNodeInteraction.textLayout(): TextLayoutResult {
    val results = mutableListOf<TextLayoutResult>()
    performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
    return results.first()
}

/** Where a book card's text sits: its title's lines, and the space above and below its second line. */
data class CardText(
    val titleLines: Int,
    /** The height of one line of the title. */
    val titleLineHeight: Dp,
    /** From the bottom of the title's last line of text to the top of the second line. */
    val gapAboveSecondLine: Dp,
    /** From the bottom of the second line to the bottom of the card. */
    val spaceBelowSecondLine: Dp,
)

/** The text of the card titled [title], whose second line reads [secondLine]; both are the only ones on screen. */
fun ComposeTestRule.cardText(
    title: String,
    secondLine: String,
): CardText {
    val titleNode = onNodeWithText(title, useUnmergedTree = true)
    val layout = titleNode.textLayout()
    val titleTextBottom =
        titleNode.getUnclippedBoundsInRoot().top + with(density) { layout.getLineBottom(layout.lineCount - 1).toDp() }
    val second = onNodeWithText(secondLine, useUnmergedTree = true).getUnclippedBoundsInRoot()
    val card = onNode(hasClickAction() and hasText(title)).getUnclippedBoundsInRoot()
    return CardText(
        titleLines = layout.lineCount,
        titleLineHeight = with(density) { (layout.getLineBottom(0) - layout.getLineTop(0)).toDp() },
        gapAboveSecondLine = second.top - titleTextBottom,
        spaceBelowSecondLine = card.bottom - second.bottom,
    )
}

/** Fails unless [actual] is [expected], within half a dp. */
fun assertDpEquals(
    message: String,
    expected: Dp,
    actual: Dp,
) = assertEquals(message, expected.value, actual.value, TOLERANCE.value)

private val TOLERANCE = 0.5.dp
private const val MAX_STEPS = 200
