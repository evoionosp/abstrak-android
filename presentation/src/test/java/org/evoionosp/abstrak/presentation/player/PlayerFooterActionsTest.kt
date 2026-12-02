package org.evoionosp.abstrak.presentation.player
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.player.sheets.PlayerSheet
import org.evoionosp.abstrak.presentation.testing.assertShowsWhole
import org.evoionosp.abstrak.presentation.testing.textLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlayerFooterActionsTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `the actions share one width, each centered in a quarter of the row`() {
        composeRule.setContent {
            PlayerFooterActions(sleepLabel = "Zz", speedLabel = "1x", hasBookmarks = false, onOpenSheet = {})
        }
        val activity = composeRule.activity
        val bounds =
            listOf(
                R.string.now_playing_sleep,
                R.string.now_playing_speed,
                R.string.now_playing_chapters,
                R.string.now_playing_bookmarks,
            ).map { action(activity.getString(it)) }
        val rowWidth =
            composeRule
                .onRoot()
                .getBoundsInRoot()
                .width.value
        bounds.forEach { assertEquals(bounds[2].width.value, it.width.value, 0.5f) }
        bounds.forEachIndexed { index, rect ->
            val center = (rect.left.value + rect.right.value) / 2
            assertEquals(rowWidth * (2 * index + 1) / 8, center, 1f)
        }
    }

    @Test
    fun `bookmarks opens the bookmarks sheet`() {
        val opened = mutableListOf<PlayerSheet>()
        composeRule.setContent {
            PlayerFooterActions(sleepLabel = "Zz", speedLabel = "1x", hasBookmarks = true, onOpenSheet = { opened += it })
        }
        composeRule.onNode(hasText(composeRule.activity.getString(R.string.now_playing_bookmarks)) and hasClickAction()).performClick()
        assertEquals(listOf(PlayerSheet.BOOKMARKS), opened)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xxhdpi", fontScale = 2f)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `at twice the text size every label is one line, whole`() {
        composeRule.setContent {
            // the player's own margins
            Box(Modifier.padding(horizontal = 24.dp)) {
                PlayerFooterActions(sleepLabel = "Zz", speedLabel = "1x", hasBookmarks = false, onOpenSheet = {})
            }
        }
        listOf(
            R.string.now_playing_sleep,
            R.string.now_playing_speed,
            R.string.now_playing_chapters,
            R.string.now_playing_bookmarks,
        ).map { composeRule.activity.getString(it) }
            .forEach { label ->
                val node = composeRule.onNodeWithText(label, useUnmergedTree = true)
                val layout = node.textLayout()
                assertEquals("$label's lines", 1, layout.lineCount)
                assertEquals("$label shows to its last letter", label.length, layout.getLineEnd(0))
                assertFalse("$label ends in an ellipsis", layout.isLineEllipsized(0))
                node.assertShowsWhole(label)
            }
    }

    @Test
    @Config(qualifiers = "w300dp-h640dp-xxhdpi", fontScale = 2f)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `at twice the text size in a narrow window every label is still one line, whole`() {
        composeRule.setContent {
            Box(Modifier.padding(horizontal = 24.dp)) {
                PlayerFooterActions(sleepLabel = "Zz", speedLabel = "1x", hasBookmarks = false, onOpenSheet = {})
            }
        }
        labels().forEach { label ->
            val node = composeRule.onNodeWithText(label, useUnmergedTree = true)
            val layout = node.textLayout()
            assertEquals("$label's lines", 1, layout.lineCount)
            assertEquals("$label shows to its last letter", label.length, layout.getLineEnd(0))
            assertFalse("$label ends in an ellipsis", layout.isLineEllipsized(0))
            node.assertShowsWhole(label)
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xxhdpi", fontScale = 2f)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `at twice the text size sleep and speed keep their size, as the icons do, and the labels share one line`() {
        composeRule.setContent {
            Box(Modifier.padding(horizontal = 24.dp)) {
                PlayerFooterActions(sleepLabel = "Zz", speedLabel = "1x", hasBookmarks = false, onOpenSheet = {})
            }
        }
        listOf("Zz", "1x").forEach { value ->
            val layout = composeRule.onNodeWithText(value, useUnmergedTree = true).textLayout()
            assertEquals("$value's text size", 1f, layout.layoutInput.density.fontScale)
        }
        val tops =
            labels().map { label ->
                composeRule
                    .onNodeWithText(label, useUnmergedTree = true)
                    .getBoundsInRoot()
                    .top.value
            }
        tops.forEach { assertEquals(tops[0], it, 0.5f) }
        val labelLayout = composeRule.onNodeWithText(labels()[0], useUnmergedTree = true).textLayout()
        assertEquals("the labels follow the text size", 2f, labelLayout.layoutInput.density.fontScale)
    }

    private fun labels(): List<String> =
        listOf(
            R.string.now_playing_sleep,
            R.string.now_playing_speed,
            R.string.now_playing_chapters,
            R.string.now_playing_bookmarks,
        ).map { composeRule.activity.getString(it) }

    private fun action(label: String): DpRect = composeRule.onNode(hasText(label) and hasClickAction()).getBoundsInRoot()
}
