package org.evoionosp.abstrak.presentation.bookdetails.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.bookdetails.BookDetailsAction
import org.evoionosp.abstrak.presentation.bookdetails.BookDetailsUiState
import org.evoionosp.abstrak.presentation.bookdetails.DetailsState
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakTheme
import org.evoionosp.abstrak.presentation.designsystem.theme.ThemePreference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The action card at Book Details' widths. Real text measuring, which decides whether its progress buttons show their labels. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1000dp-h1200dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BookPrimaryActionsTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var cardWidth by mutableStateOf(PHONE_411)
    private var fontScale by mutableStateOf(1f)
    private val actions = mutableListOf<BookDetailsAction>()

    private val markFinished get() = composeRule.activity.getString(R.string.book_details_mark_finished)
    private val resetProgress get() = composeRule.activity.getString(R.string.book_details_reset_progress)
    private val markNotFinished get() = composeRule.activity.getString(R.string.book_details_mark_not_finished)

    private fun show(state: BookDetailsUiState = STARTED) {
        composeRule.setContent {
            AbstrakTheme(themePreference = ThemePreference.LIGHT, animateColors = false) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    Box(Modifier.width(cardWidth)) { BookPrimaryActions(state = state, onAction = { actions += it }) }
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun at(
        width: Dp,
        scale: Float = 1f,
    ) {
        cardWidth = width
        fontScale = scale
        composeRule.waitForIdle()
    }

    /** A button, labelled or by its icon alone: either way named [label] for TalkBack. */
    private fun buttonNode(label: String) = composeRule.onNode((hasText(label) or hasContentDescription(label)) and hasClickAction())

    private fun button(label: String): DpRect = buttonNode(label).getUnclippedBoundsInRoot()

    /** Whether the label shows as text, rather than the icon alone. */
    private fun labelled(label: String) = composeRule.onAllNodesWithText(label, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun layout(label: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        composeRule
            .onNodeWithText(label, useUnmergedTree = true)
            .fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult]
            .action
            ?.invoke(results)
        return results.first()
    }

    private fun assertWhole(
        label: String,
        where: String,
    ) {
        val layout = layout(label)
        assertFalse("$label cut short $where", layout.isLineEllipsized(layout.lineCount - 1))
    }

    private fun assertSideBySide(where: String) {
        val mark = button(markFinished)
        val reset = button(resetProgress)
        assertEquals("one row $where", mark.top, reset.top)
        assertTrue("Mark finished first $where", mark.right <= reset.left)
        // each half the card, less its 12dp padding a side and the 2dp between them
        listOf(mark, reset).forEach { assertEquals(where, ((cardWidth - 26.dp) / 2).value, (it.right - it.left).value, 1f) }
    }

    private fun assertLabelled(where: String) {
        assertSideBySide(where)
        listOf(markFinished, resetProgress).forEach { label ->
            assertEquals("$label on one line $where", 1, layout(label).lineCount)
            assertWhole(label, where)
        }
    }

    private fun assertIconsAlone(where: String) {
        assertSideBySide(where)
        listOf(markFinished, resetProgress).forEach { label ->
            assertFalse("$label shows as text $where", labelled(label))
            buttonNode(label).assert(hasContentDescription(label))
        }
    }

    @Test
    fun `on a 384dp or wider phone at the default text size, the two show their labels side by side, whole`() {
        show()
        listOf(PHONE_384, PHONE_393, PHONE_411, PHONE_448).forEach { width ->
            at(width)
            assertLabelled("at ${width.value}dp")
        }
    }

    @Test
    fun `where both labels can't fit whole, the buttons show their icons alone, side by side, named for TalkBack`() {
        show()
        listOf(PHONE_360 to 1f, PHONE_411 to 1.3f, PHONE_411 to 2f, LANDSCAPE_PANE to 1f).forEach { (width, scale) ->
            at(width, scale)
            assertIconsAlone("at ${width.value}dp and ${scale}x")
        }
    }

    @Test
    fun `no label is cut short, from a 320dp phone to a tablet, at any text size`() {
        show()
        val widths = listOf(PHONE_320, PHONE_360, PHONE_384, PHONE_393, PHONE_411, PHONE_448, SMALL_LANDSCAPE_PANE, LANDSCAPE_PANE, TABLET)
        widths.forEach { width ->
            listOf(1f, 1.15f, 1.3f, 1.5f, 1.8f, 2f).forEach { scale ->
                at(width, scale)
                val where = "at ${width.value}dp and ${scale}x"
                assertEquals(where, labelled(markFinished), labelled(resetProgress))
                if (labelled(resetProgress)) assertLabelled(where) else assertIconsAlone(where)
            }
        }
    }

    @Test
    fun `a long press on a button showing its icon alone shows its label in a tooltip, for a while`() {
        show()
        at(PHONE_360)
        buttonNode(resetProgress).performTouchInput { longClick() }
        composeRule.onNodeWithText(resetProgress).assertIsDisplayed()
        composeRule.mainClock.advanceTimeBy(2_000)
        composeRule.onNodeWithText(resetProgress).assertDoesNotExist()
        assertEquals(emptyList<BookDetailsAction>(), actions)
        buttonNode(markFinished).performTouchInput { longClick() }
        composeRule.onNodeWithText(markFinished).assertIsDisplayed()
    }

    @Test
    fun `labelled or by their icons alone, the buttons still act`() {
        show()
        at(PHONE_360)
        buttonNode(markFinished).performClick()
        buttonNode(resetProgress).performClick()
        at(PHONE_411)
        buttonNode(markFinished).performClick()
        assertEquals(
            listOf(BookDetailsAction.MarkFinished, BookDetailsAction.ResetProgress, BookDetailsAction.MarkFinished),
            actions,
        )
    }

    @Test
    fun `Reset progress with nothing to reset is off, labelled or not`() {
        show(STARTED.copy(progressSeconds = 0.0))
        listOf(PHONE_411, PHONE_360).forEach { width ->
            at(width)
            buttonNode(resetProgress).assertIsNotEnabled()
            buttonNode(markFinished).assertIsEnabled()
        }
    }

    @Test
    fun `while a change of place saves, and a moment after, its buttons wait`() {
        show(STARTED.copy(isChangingPlace = true))
        listOf(PHONE_411, PHONE_360).forEach { width ->
            at(width)
            buttonNode(markFinished).assertIsNotEnabled()
            buttonNode(resetProgress).assertIsNotEnabled()
        }
    }

    @Test
    fun `a book just marked finished keeps Mark not finished waiting while that saves`() {
        show(FINISHED.copy(isChangingPlace = true))
        buttonNode(markNotFinished).assertIsNotEnabled()
        buttonNode(markNotFinished).performClick()
        assertEquals(emptyList<BookDetailsAction>(), actions)
    }

    @Test
    fun `a finished book's Mark not finished spans the card, whole at any text size`() {
        show(FINISHED)
        listOf(PHONE_320, PHONE_411, LANDSCAPE_PANE).forEach { width ->
            listOf(1f, 2f).forEach { scale ->
                at(width, scale)
                val where = "at ${width.value}dp and ${scale}x"
                assertEquals(where, (width - 24.dp).value, button(markNotFinished).let { it.right - it.left }.value, 1f)
                assertWhole(markNotFinished, where)
            }
        }
    }

    private companion object {
        val STARTED =
            BookDetailsUiState(
                details = DetailsState.LOADED,
                audiobook = Audiobook("book-1", "lib-1", "Aesop's Fables", "Aesop", "", null, 300L),
                progressSeconds = 150.0,
                totalSeconds = 300.0,
            )
        val FINISHED = STARTED.copy(isFinished = true)

        // the page less 16dp a side
        val PHONE_320 = 288.dp
        val PHONE_360 = 328.dp
        val PHONE_384 = 352.dp
        val PHONE_393 = 361.dp
        val PHONE_411 = 379.dp
        val PHONE_448 = 416.dp

        // 42% of a landscape window, less 24dp a side
        val SMALL_LANDSCAPE_PANE = 780.dp * 0.42f - 48.dp
        val LANDSCAPE_PANE = 891.dp * 0.42f - 48.dp

        // a tablet in portrait, 800dp, less 16dp a side
        val TABLET = 768.dp
    }
}
