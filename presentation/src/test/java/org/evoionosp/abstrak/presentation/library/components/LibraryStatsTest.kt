package org.evoionosp.abstrak.presentation.library.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.presentation.testing.assertDpEquals
import org.evoionosp.abstrak.presentation.testing.assertShowsWhole
import org.evoionosp.abstrak.presentation.testing.textLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibraryStatsTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `the three totals share the width side by side, each read with what it counts`() {
        show(books = 248, authors = 131, hours = 2_316.4)
        val cards = listOf("248" to "Books", "131" to "Authors", "2,316.4" to "Hours").map { card(it) }
        assertDpEquals("The first card's start", 0.dp, cards.first().left)
        assertDpEquals("The last card's end", 411.dp, cards.last().right)
        cards.zipWithNext { one, next ->
            assertDpEquals("Tops", one.top, next.top)
            assertDpEquals("The gap between two cards", 4.dp, next.left - one.right)
            assertDpEquals("Widths", one.right - one.left, next.right - next.left)
        }
    }

    @Test
    fun `a number stays clear of the shape in its card's corner`() {
        show(books = 248, authors = 131, hours = 2_316.4)
        val number = composeRule.onNodeWithText("2,316.4", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val shapeTop = card("2,316.4" to "Hours").bottom - 41.dp
        assertTrue("$number runs into the shape, which starts at $shapeTop", number.bottom <= shapeTop + 0.5.dp)
    }

    @Test
    fun `a large library's numbers share the size at which the longest fits`() {
        show(books = 1_482, authors = 1_207, hours = 21_305.5)
        val sizes =
            LARGE.map { (number, _) ->
                val text = composeRule.onNodeWithText(number, useUnmergedTree = true)
                text.assertShowsWhole(number)
                text
                    .textLayout()
                    .layoutInput.style.fontSize.value
            }
        assertEquals(1, sizes.distinct().size)
        assertTrue("$sizes", sizes.first() in 18f..27.75f)
    }

    @Test
    fun `at twice the font size they go one under the other, each on one line`() = assertStacked(fontScale = 2f)

    @Test
    @Config(qualifiers = "w320dp-h640dp-xxhdpi")
    fun `on a small phone a large library's go one under the other too`() = assertStacked(fontScale = 1f)

    private fun assertStacked(fontScale: Float) {
        // the page's own margins on either side
        show(books = 1_482, authors = 1_207, hours = 21_305.5, fontScale = fontScale, margin = 16.dp)
        val cards = LARGE.map { card(it) }
        cards.zipWithNext { one, next -> assertDpEquals("The gap between two cards", 4.dp, next.top - one.bottom) }
        LARGE.flatMap { it.toList() }.forEach {
            val text = composeRule.onNodeWithText(it, useUnmergedTree = true)
            text.assertShowsWhole(it)
            assertEquals("$it wrapped", 1, text.textLayout().lineCount)
        }
    }

    private fun card(figure: Pair<String, String>) =
        composeRule.onNode(hasText(figure.first) and hasText(figure.second)).getUnclippedBoundsInRoot()

    private fun show(
        books: Int,
        authors: Int,
        hours: Double,
        fontScale: Float = 1f,
        margin: Dp = 0.dp,
    ) {
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                LibraryStats(
                    booksCount = books,
                    authorsCount = authors,
                    hoursCount = hours,
                    modifier = Modifier.padding(horizontal = margin),
                )
            }
        }
        composeRule.waitForIdle()
    }

    private companion object {
        val LARGE = listOf("1,482" to "Books", "1,207" to "Authors", "21,305.5" to "Hours")
    }
}
