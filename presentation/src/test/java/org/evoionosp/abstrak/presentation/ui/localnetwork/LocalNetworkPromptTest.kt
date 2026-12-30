package org.evoionosp.abstrak.presentation.ui.localnetwork
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.evoionosp.abstrak.domain.testing.FakeLocalNetworkAccess
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.snackbar.AbstrakSnackbar
import org.evoionosp.abstrak.presentation.ui.message.ShowSnackbarMessages
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The prompt shows only while local network access is missing, a grant made in the settings included. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LocalNetworkPromptTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()
    private val snackbar = SnackbarController()
    private val access = FakeLocalNetworkAccess(granted = false)
    private val prompt = LocalNetworkPrompt(snackbar, access)
    private val hostState = SnackbarHostState()
    private val needed = ApplicationProvider.getApplicationContext<Context>().getString(R.string.local_network_needed)

    @Test
    fun `a prompt from requests held back while the app was away doesn't show once access was granted meanwhile`() {
        // held back while the user was in the settings, where they granted access; the app hasn't read it yet
        runBlocking { prompt.show("Server request") }
        access.permission = true
        showHost()
        composeRule.onNodeWithText(needed).assertDoesNotExist()
        assertEquals(null, hostState.currentSnackbarData)
        // read as it would have shown
        assertEquals(true, access.granted.value)
    }

    @Test
    fun `a grant dismisses the prompt that shows`() {
        showHost()
        runBlocking { prompt.show("Server request") }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(needed).assertIsDisplayed()
        access.permission = true
        access.recheck()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(needed).assertDoesNotExist()
    }

    private fun showHost() {
        composeRule.setContent {
            ShowSnackbarMessages(controller = snackbar, hostState = hostState)
            SnackbarHost(hostState) { AbstrakSnackbar(it) }
        }
        composeRule.waitForIdle()
    }
}
