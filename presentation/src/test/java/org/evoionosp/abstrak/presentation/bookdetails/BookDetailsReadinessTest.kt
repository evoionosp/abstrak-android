package org.evoionosp.abstrak.presentation.bookdetails

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import kotlinx.coroutines.CompletableDeferred
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BookDetailsReadinessTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var colorsSettled by mutableStateOf(false)
    private val images = CompletableDeferred<Unit>()

    private fun show(timeoutMillis: Long = 60_000L) {
        composeRule.setContent {
            val ready =
                rememberPageReady(
                    key = "book",
                    colorsSettled = colorsSettled,
                    loadImages = { images.await() },
                    timeoutMillis = timeoutMillis,
                )
            Text(if (ready) "ready" else "waiting")
        }
        composeRule.waitForIdle()
    }

    @Test
    fun `the page waits for its cover's colors and its images both`() {
        show()
        composeRule.onNodeWithText("waiting").assertExists()
        images.complete(Unit)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("waiting").assertExists()
        colorsSettled = true
        composeRule.waitForIdle()
        composeRule.onNodeWithText("ready").assertExists()
    }

    @Test
    fun `colors without the images aren't enough`() {
        show()
        colorsSettled = true
        composeRule.waitForIdle()
        composeRule.onNodeWithText("waiting").assertExists()
    }

    @Test
    fun `after the timeout the page shows with whatever has loaded`() {
        composeRule.mainClock.autoAdvance = false
        show(timeoutMillis = 3_000L)
        composeRule.mainClock.advanceTimeBy(2_000L)
        composeRule.onNodeWithText("waiting").assertExists()
        composeRule.mainClock.advanceTimeBy(1_100L)
        composeRule.onNodeWithText("ready").assertExists()
    }
}
