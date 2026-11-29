package org.evoionosp.abstrak.presentation.ui.book
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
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

    private fun show(showProgress: Boolean) {
        composeRule.setContent {
            CompositionLocalProvider(LocalAccessToken provides "") {
                BookArtworkPanel(
                    coverUrl = "",
                    title = "Dune",
                    author = "Frank Herbert",
                    progress = 0.4f,
                    showProgress = showProgress,
                )
            }
        }
        composeRule.waitForIdle()
    }
}
