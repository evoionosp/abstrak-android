package org.evoionosp.abstrak.presentation.ui.book
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.presentation.ui.image.LocalAccessToken
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class BookArtworkPanelTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val progressBars = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)

    @Test
    fun `the book progress bar shows under the cover by default`() {
        show(showProgress = true)
        composeRule.onAllNodes(progressBars).assertCountEquals(1)
    }

    @Test
    fun `hiding the progress keeps the cover and title, without the bar`() {
        show(showProgress = false)
        composeRule.onAllNodes(progressBars).assertCountEquals(0)
        composeRule.onAllNodesWithText("Dune").assertCountEquals(1)
    }

    @Test
    fun `paused, the cover shows at its resting size and grows to fill its space while playing`() {
        var playing by mutableStateOf(false)
        show(showProgress = true, isPlaying = { playing }, restingCoverSize = 240.dp, width = 360.dp)
        // the bar keeps to the cover's width, so it shows how big the cover is drawn
        composeRule.onNode(progressBars).assertWidthIsEqualTo(240.dp)
        playing = true
        composeRule.waitForIdle()
        composeRule.onNode(progressBars).assertWidthIsEqualTo(360.dp)
        playing = false
        composeRule.waitForIdle()
        composeRule.onNode(progressBars).assertWidthIsEqualTo(240.dp)
    }

    @Test
    fun `without a resting size the cover always fills its space`() {
        show(showProgress = true, isPlaying = { false }, restingCoverSize = null, width = 360.dp)
        composeRule.onNode(progressBars).assertWidthIsEqualTo(360.dp)
    }

    private fun show(
        showProgress: Boolean,
        isPlaying: () -> Boolean = { true },
        restingCoverSize: Dp? = null,
        width: Dp? = null,
    ) {
        composeRule.setContent {
            CompositionLocalProvider(LocalAccessToken provides "") {
                BookArtworkPanel(
                    coverUrl = "",
                    title = "Dune",
                    author = "Frank Herbert",
                    progress = 0.4f,
                    showProgress = showProgress,
                    isPlaying = isPlaying(),
                    restingCoverSize = restingCoverSize,
                    modifier = if (width != null) Modifier.width(width) else Modifier,
                )
            }
        }
        composeRule.waitForIdle()
    }
}
