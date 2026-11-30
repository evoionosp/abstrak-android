package org.evoionosp.abstrak.presentation.bookdetails.components

import android.content.ClipboardManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.snackbar.SnackbarType
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakTheme
import org.evoionosp.abstrak.presentation.designsystem.theme.ThemePreference
import org.evoionosp.abstrak.presentation.ui.message.LocalSnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarMessage
import org.evoionosp.abstrak.presentation.ui.message.UiText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Real text measuring, so the names' rows are as wide as their text makes them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BookCreditsTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val authoredBy get() = composeRule.activity.getString(R.string.book_details_authored_by)
    private val narratedBy get() = composeRule.activity.getString(R.string.book_details_narrated_by)

    /** Volume 07's ten readers: more than a phone's width holds. */
    private val narrators =
        listOf(
            "Kim Braun",
            "Marian Brown",
            "Mike Phillips",
            "rk",
            "Paul Harvey",
            "fenchurch",
            "Gail",
            "Christine Dewar",
            "Desdemona",
            "Melanie",
        )

    private val snackbar = SnackbarController()
    private val haptics = mutableListOf<HapticFeedbackType>()

    /** On Android 14, which confirms a copy itself; [confirmsCopy] stands in for an earlier one. */
    private fun show(
        authors: List<String>,
        narrators: List<String>,
        fontScale: Float = 1f,
        confirmsCopy: Boolean? = null,
    ) {
        composeRule.setContent {
            AbstrakTheme(themePreference = ThemePreference.LIGHT, animateColors = false) {
                CompositionLocalProvider(
                    LocalDensity provides Density(LocalDensity.current.density, fontScale = fontScale),
                    LocalSnackbarController provides snackbar,
                    LocalHapticFeedback provides
                        object : HapticFeedback {
                            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                                haptics += hapticFeedbackType
                            }
                        },
                ) {
                    // the page's margin, 20dp, as Book Details passes it
                    if (confirmsCopy == null) {
                        BookCredits(authors = authors, narrators = narrators)
                    } else {
                        BookCredits(authors = authors, narrators = narrators, confirmsCopy = confirmsCopy)
                    }
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun copied(): String? =
        composeRule.activity
            .getSystemService(ClipboardManager::class.java)
            .primaryClip
            ?.getItemAt(0)
            ?.text
            ?.toString()

    private fun nextMessage(): SnackbarMessage? = runBlocking { withTimeoutOrNull(500) { snackbar.messages.first() } }

    private fun pill(name: String) = composeRule.onNodeWithText(name, useUnmergedTree = true)

    /** Where a name's own text is, inside its pill (16dp in). */
    private fun textAt(text: String): DpRect = composeRule.onNodeWithText(text, useUnmergedTree = true).getUnclippedBoundsInRoot()

    private fun iconAt(description: String): DpRect =
        composeRule.onNodeWithContentDescription(description, useUnmergedTree = true).getUnclippedBoundsInRoot()

    private val screenRight get() = composeRule.onRoot().getUnclippedBoundsInRoot().right

    /** The node TalkBack lands on: the whole line, its icon included. */
    private fun lineFor(description: String) =
        composeRule.onNode(hasScrollAction() and hasAnyDescendant(hasContentDescription(description)), useUnmergedTree = true)

    @Test
    fun `each line is one row, its icon first, and both lines' names start together`() {
        show(authors = listOf("Terry Pratchett", "Neil Gaiman"), narrators = narrators)
        assertEquals(1, listOf("Terry Pratchett", "Neil Gaiman").map { textAt(it).top }.distinct().size)
        assertEquals(1, narrators.map { textAt(it).top }.distinct().size)
        assertTrue(textAt("Kim Braun").top >= textAt("Terry Pratchett").bottom)
        // the icons at the page's margin, the names after them
        assertEquals(20f, iconAt(authoredBy).left.value, 0.5f)
        assertEquals(20f, iconAt(narratedBy).left.value, 0.5f)
        assertTrue(textAt("Terry Pratchett").left > iconAt(authoredBy).right)
        assertEquals(textAt("Terry Pratchett").left.value, textAt("Kim Braun").left.value, 0.5f)
        // an icon sits on its names' row
        assertEquals(center(iconAt(authoredBy)), center(textAt("Terry Pratchett")), 1f)
        assertEquals(center(iconAt(narratedBy)), center(textAt("Kim Braun")), 1f)
        // ten narrators run on past the screen's edge instead of wrapping
        assertTrue(textAt("Melanie").left > screenRight)
    }

    @Test
    fun `the names scroll sideways out to the screen's edge, and the icon stays put`() {
        show(authors = listOf("Aesop"), narrators = narrators)
        val icon = iconAt(narratedBy)
        val firstName = textAt("Kim Braun")
        val names =
            composeRule.onNode(
                hasScrollAction() and hasAnyDescendant(hasText("Kim Braun")) and
                    !hasAnyDescendant(hasContentDescription(narratedBy)),
                useUnmergedTree = true,
            )
        // the names' row reaches the screen's edge, so a pill isn't cut off at the page's margin
        assertEquals(screenRight.value, names.getUnclippedBoundsInRoot().right.value, 0.5f)
        names.performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        assertTrue(textAt("Kim Braun").left < firstName.left)
        assertEquals(icon, iconAt(narratedBy))
        assertEquals(firstName.top, textAt("Kim Braun").top)
        // the authors' line doesn't move with it
        assertEquals(textAt("Aesop").left.value, firstName.left.value, 0.5f)
    }

    @Test
    fun `scrolled to its end, a line's last name stops the page's margin short of the edge`() {
        show(authors = listOf("Aesop"), narrators = narrators)
        lineFor(narratedBy).performSemanticsAction(SemanticsActions.ScrollBy) { it(5_000f, 0f) }
        composeRule.waitForIdle()
        // the text ends 16dp inside its pill, which ends 20dp inside the screen
        assertEquals(screenRight.value - 20f - 16f, textAt("Melanie").right.value, 1f)
    }

    @Test
    fun `TalkBack reads each line as one, the icon's description and then every name`() {
        show(authors = listOf("Terry Pratchett", "Neil Gaiman"), narrators = narrators)
        assertEquals(listOf(authoredBy), merged(authoredBy, SemanticsProperties.ContentDescription))
        assertEquals(listOf("Terry Pratchett", "Neil Gaiman"), merged(authoredBy, SemanticsProperties.Text)?.map { it.text })
        assertEquals(listOf(narratedBy), merged(narratedBy, SemanticsProperties.ContentDescription))
        // the names out of view too
        assertEquals(narrators, merged(narratedBy, SemanticsProperties.Text)?.map { it.text })
    }

    /** Android's screen reader scrolls only the node it's on, so the line itself has to scroll. */
    @Test
    fun `TalkBack can scroll the line it's on`() {
        show(authors = listOf("Aesop"), narrators = narrators)
        val line = lineFor(narratedBy)
        line.assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange))
        val firstName = textAt("Kim Braun").left
        line.performSemanticsAction(SemanticsActions.ScrollBy) { it(300f, 0f) }
        composeRule.waitForIdle()
        assertTrue(textAt("Kim Braun").left < firstName)
        assertEquals(20f, iconAt(narratedBy).left.value, 0.5f)
    }

    @Test
    fun `a long press on a line's icon shows what it stands for in a tooltip, for a while, and copies nothing`() {
        show(authors = listOf("Terry Pratchett"), narrators = narrators)
        composeRule.onNodeWithContentDescription(narratedBy, useUnmergedTree = true).performTouchInput { longClick() }
        composeRule.onNodeWithText(narratedBy).assertIsDisplayed()
        composeRule.onNodeWithText(authoredBy).assertDoesNotExist()
        assertNull(copied())
        assertEquals(emptyList<HapticFeedbackType>(), haptics)
        composeRule.mainClock.advanceTimeBy(2_000)
        composeRule.onNodeWithText(narratedBy).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(authoredBy, useUnmergedTree = true).performTouchInput { longClick() }
        composeRule.onNodeWithText(authoredBy).assertIsDisplayed()
    }

    /** Material's own long press would make the icon a stop of its own, splitting the line. */
    @Test
    fun `with its tooltip, a line is still one stop for TalkBack, with no click or long click of its own`() {
        show(authors = listOf("Terry Pratchett", "Neil Gaiman"), narrators = narrators)
        val icon =
            composeRule
                .onNodeWithContentDescription(authoredBy, useUnmergedTree = true)
                .fetchSemanticsNode()
        assertFalse(icon.config.contains(SemanticsActions.OnLongClick))
        assertFalse(icon.config.isMergingSemanticsOfDescendants)
        val line = composeRule.onNodeWithContentDescription(authoredBy).fetchSemanticsNode()
        assertEquals(listOf("Terry Pratchett", "Neil Gaiman"), line.config.getOrNull(SemanticsProperties.Text)?.map { it.text })
        assertFalse(line.config.contains(SemanticsActions.OnLongClick))
        assertFalse(line.config.contains(SemanticsActions.OnClick))
    }

    @Test
    fun `a long press on a name copies exactly that name, with haptic feedback`() {
        show(authors = listOf("Terry Pratchett", "Neil Gaiman"), narrators = narrators)
        pill("Neil Gaiman").performTouchInput { longClick() }
        composeRule.waitForIdle()
        assertEquals("Neil Gaiman", copied())
        assertEquals(listOf(HapticFeedbackType.LongPress), haptics)
        pill("Marian Brown").performTouchInput { longClick() }
        composeRule.waitForIdle()
        assertEquals("Marian Brown", copied())
    }

    @Test
    fun `a tap on a name does nothing, and nothing in the credits is clickable`() {
        show(authors = listOf("Terry Pratchett"), narrators = narrators)
        composeRule.onAllNodes(hasClickAction(), useUnmergedTree = true).assertCountEquals(0)
        composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick), useUnmergedTree = true).assertCountEquals(0)
        pill("Terry Pratchett").performTouchInput { click() }
        pill("Kim Braun").performTouchInput { click() }
        composeRule.waitForIdle()
        assertNull(copied())
        assertEquals(emptyList<HapticFeedbackType>(), haptics)
    }

    @Test
    fun `a swipe across the names scrolls them and copies nothing`() {
        show(authors = listOf("Aesop"), narrators = narrators)
        val firstName = textAt("Kim Braun")
        pill("Marian Brown").performTouchInput { swipeLeft(startX = centerX, endX = centerX - 300f) }
        composeRule.waitForIdle()
        assertTrue(textAt("Kim Braun").left < firstName.left)
        assertNull(copied())
        assertEquals(emptyList<HapticFeedbackType>(), haptics)
    }

    /** Once the row has taken the drag, the press is a scroll, however long it lasts. */
    @Test
    fun `holding still once a swipe has started to scroll copies nothing`() {
        show(authors = listOf("Aesop"), narrators = narrators)
        // the same press, moving less than a scroll takes, is a long press
        pill("Aesop").performTouchInput {
            down(center)
            moveBy(Offset(-2f, 0f))
            advanceEventTime(2_000)
            up()
        }
        composeRule.waitForIdle()
        assertEquals("Aesop", copied())
        haptics.clear()
        val firstName = textAt("Kim Braun")
        pill("Marian Brown").performTouchInput {
            down(center)
            moveBy(Offset(-150f, 0f))
            advanceEventTime(2_000)
            up()
        }
        composeRule.waitForIdle()
        assertTrue(textAt("Kim Braun").left < firstName.left)
        assertEquals("Aesop", copied())
        assertEquals(emptyList<HapticFeedbackType>(), haptics)
    }

    @Test
    fun `TalkBack copies any name from the line, which stays one stop with its scrolling`() {
        show(authors = listOf("Terry Pratchett", "Neil Gaiman"), narrators = narrators)
        val line = composeRule.onNodeWithContentDescription(authoredBy)
        val actions = line.fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(listOf("Copy Terry Pratchett", "Copy Neil Gaiman"), actions.map { it.label })
        assertEquals(
            narrators.map { composeRule.activity.getString(R.string.book_details_copy_credit, it) },
            merged(narratedBy, SemanticsActions.CustomActions)?.map { it.label },
        )
        assertTrue(actions[1].action())
        composeRule.waitForIdle()
        assertEquals("Neil Gaiman", copied())
        // still one node, the names its text, and the node TalkBack scrolls
        assertEquals(listOf("Terry Pratchett", "Neil Gaiman"), merged(authoredBy, SemanticsProperties.Text)?.map { it.text })
        composeRule.onAllNodes(hasText("Neil Gaiman")).assertCountEquals(1)
        line.assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange))
        line.assert(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollBy))
    }

    @Test
    fun `from Android 13 a copy shows no snackbar, as the system confirms it`() {
        show(authors = listOf("Terry Pratchett"), narrators = narrators)
        pill("Terry Pratchett").performTouchInput { longClick() }
        composeRule.waitForIdle()
        assertEquals("Terry Pratchett", copied())
        assertNull(nextMessage())
    }

    @Test
    fun `below Android 13 a copy says so in a snackbar`() {
        show(authors = listOf("Terry Pratchett"), narrators = narrators, confirmsCopy = true)
        pill("Terry Pratchett").performTouchInput { longClick() }
        composeRule.waitForIdle()
        assertEquals("Terry Pratchett", copied())
        assertEquals(SnackbarMessage(UiText.Resource(R.string.copied), SnackbarType.INFO), nextMessage())
    }

    @Test
    fun `with twice the font each line is still one row, its names whole, its icon on their row`() {
        val narrators = listOf("Kim Braun", "Christine Dewar", "Kara Shallenberg (1969-2023)")
        show(authors = listOf("Aesop"), narrators = narrators, fontScale = 2f)
        assertEquals(1, narrators.map { textAt(it).top }.distinct().size)
        narrators.forEach { assertFalse("$it was cut short", textLayout(it).isLineEllipsized(0)) }
        assertEquals(center(iconAt(narratedBy)), center(textAt("Kim Braun")), 1f)
        assertEquals(center(iconAt(authoredBy)), center(textAt("Aesop")), 1f)
        assertTrue(textAt("Kim Braun").top >= textAt("Aesop").bottom)
    }

    @Test
    fun `without authors there is no authors' line`() {
        show(authors = emptyList(), narrators = listOf("Stephen Briggs"))
        composeRule.onNodeWithContentDescription(authoredBy, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(narratedBy, useUnmergedTree = true).assertExists()
    }

    @Test
    fun `without narrators there is no narrators' line`() {
        show(authors = listOf("Aesop"), narrators = emptyList())
        composeRule.onNodeWithContentDescription(authoredBy, useUnmergedTree = true).assertExists()
        composeRule.onNodeWithContentDescription(narratedBy, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `without authors or narrators there are no credits`() {
        show(authors = emptyList(), narrators = emptyList())
        composeRule.onNodeWithContentDescription(authoredBy, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(narratedBy, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onAllNodes(hasScrollAction(), useUnmergedTree = true).assertCountEquals(0)
    }

    private fun center(bounds: DpRect) = (bounds.top.value + bounds.bottom.value) / 2

    /** What TalkBack gets for the line [description] labels: the merged node's [key]. */
    private fun <T> merged(
        description: String,
        key: SemanticsPropertyKey<T>,
    ): T? =
        composeRule
            .onNodeWithContentDescription(description)
            .fetchSemanticsNode()
            .config
            .getOrNull(key)

    private fun textLayout(text: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        composeRule
            .onNodeWithText(text, useUnmergedTree = true)
            .fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult]
            .action
            ?.invoke(results)
        return results.first()
    }
}
