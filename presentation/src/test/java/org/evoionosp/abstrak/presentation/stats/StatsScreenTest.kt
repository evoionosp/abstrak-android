package org.evoionosp.abstrak.presentation.stats

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.ZoneId
import org.evoionosp.abstrak.domain.stats.model.ListeningHistory
import org.evoionosp.abstrak.domain.testing.testListeningHistory
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakTheme
import org.evoionosp.abstrak.presentation.designsystem.theme.ColorPalette
import org.evoionosp.abstrak.presentation.designsystem.theme.ContrastLevel
import org.evoionosp.abstrak.presentation.designsystem.theme.ThemePreference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h1200dp-xhdpi")
class StatsScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `the page has the all-time totals side by side, the week's minutes and the year's days`() {
        show(HISTORY)
        composeRule.onNodeWithText("Your Stats").assertExists()
        val figures = listOf("27" to "Items\nFinished", "1,234" to "Days\nListened", "18,240" to "Minutes\nListening")
        val tops = figures.map { (number, label) -> figure(number, label).getUnclippedBoundsInRoot().top }
        assertEquals(1, tops.distinct().size)
        composeRule.onNode(hasText("Last 7 days") and hasText("250 min")).assertExists()
        composeRule.onNode(hasText("Last 12 months") and hasText("4 days")).assertExists()
    }

    @Test
    fun `the charts read out what they show, day by day and month by month`() {
        show(HISTORY)
        composeRule
            .onNodeWithContentDescription(
                "Wednesday: 48 minutes, Thursday: 0 minutes, Friday: 0 minutes, Saturday: 0 minutes, " +
                    "Sunday: 118 minutes, Monday: 1 minute, and Today: 83 minutes",
            ).assertExists()
        year().assertExists()
        // the week's total, with its unit in full
        composeRule.onNodeWithContentDescription("250 minutes").assertExists()
    }

    @Test
    fun `today's square has the accent color, listened to or not, and no other day has it`() {
        var history by mutableStateOf(HISTORY)
        show { history }
        val accent = ColorPalette.DEFAULT.colorScheme(isDark = false, ContrastLevel.STANDARD).tertiaryContainer
        val listened = accentIn(year(), accent)
        // the last column, Tuesday's row of the lower half, as large as a square
        assertTrue("$listened", listened.right > 0.97f && listened.top in 0.72f..0.74f)
        assertEquals(listened.width, listened.height, 1f)
        history = testListeningHistory()
        composeRule.waitForIdle()
        assertEquals(listened, accentIn(composeRule.onNodeWithContentDescription("January: 0 days", substring = true), accent))
    }

    @Test
    fun `with large text the totals go one under the other, each label whole on its line`() {
        show(fontScale = 2f) { HISTORY }
        val figures = listOf("27" to "Items Finished", "1,234" to "Days Listened", "18,240" to "Minutes Listening")
        val tops = figures.map { (number, label) -> figure(number, label).getUnclippedBoundsInRoot().top }
        assertEquals(tops.sorted(), tops)
        assertEquals(3, tops.distinct().size)
    }

    @Test
    fun `with no listening the page is all there, at zero`() {
        show(testListeningHistory())
        composeRule.onAllNodesWithText("0").assertCountEquals(3)
        composeRule.onNodeWithText("0 min").assertExists()
        composeRule.onNodeWithText("0 days").assertExists()
    }

    @Test
    fun `with nothing from the server yet there are no numbers, and Back works`() {
        var backs = 0
        show(onBack = { backs++ }) { null }
        composeRule.onNodeWithText("Your Stats").assertExists()
        composeRule.onNodeWithText("Last 7 days").assertDoesNotExist()
        composeRule.onNodeWithContentDescription(composeRule.activity.getString(R.string.preferences_back)).performClick()
        assertEquals(1, backs)
    }

    private fun figure(
        number: String,
        label: String,
    ) = composeRule.onNode(hasText(number) and hasText(label))

    private fun year() = composeRule.onNodeWithContentDescription("December: 4 days", substring = true)

    /** Where [color] is in the chart: its edges as shares of the chart, its size in pixels. */
    private data class Patch(
        val right: Float,
        val top: Float,
        val width: Float,
        val height: Float,
    )

    private fun accentIn(
        chart: SemanticsNodeInteraction,
        color: Color,
    ): Patch {
        val pixels = chart.captureToImage().toPixelMap()
        val found = (0 until pixels.width).flatMap { x -> (0 until pixels.height).filter { pixels[x, it] == color }.map { x to it } }
        val columns = found.map { it.first }
        val rows = found.map { it.second }
        return Patch(
            right = (columns.max() + 1f) / pixels.width,
            top = rows.min().toFloat() / pixels.height,
            width = columns.max() - columns.min() + 1f,
            height = rows.max() - rows.min() + 1f,
        )
    }

    private fun show(history: ListeningHistory) = show { history }

    private fun show(
        fontScale: Float = 1f,
        onBack: () -> Unit = {},
        history: () -> ListeningHistory?,
    ) {
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AbstrakTheme(themePreference = ThemePreference.LIGHT, animateColors = false) {
                    StatsScreen(history = history(), nowMillis = NOON, onBackClick = onBack, miniTrailPadding = 0.dp)
                }
            }
        }
        composeRule.waitForIdle()
    }

    private companion object {
        val TODAY: LocalDate = LocalDate.of(2026, 12, 29)
        val NOON =
            TODAY
                .atTime(12, 0)
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
        val HISTORY =
            testListeningHistory(
                TODAY to 83L,
                TODAY.minusDays(1) to 1L,
                TODAY.minusDays(2) to 118L,
                TODAY.minusDays(6) to 48L,
            ).copy(itemsFinished = 27, daysListened = 1_234, totalSeconds = 18_240 * 60L)
    }
}
