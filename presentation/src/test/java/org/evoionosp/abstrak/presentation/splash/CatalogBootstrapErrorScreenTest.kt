package org.evoionosp.abstrak.presentation.splash

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.presentation.R
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class CatalogBootstrapErrorScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun string(id: Int) = composeRule.activity.getString(id)

    @Test
    fun `with offline mode on, the screen says so and offers to turn it off instead of a retry that can't work`() {
        val clicks = mutableListOf<String>()
        composeRule.setContent {
            CatalogBootstrapErrorScreen(
                error = CatalogError.CONNECTIVITY_UNAVAILABLE,
                onRetry = { clicks += "retry" },
                onLogout = { clicks += "logout" },
                isOfflineMode = true,
                onTurnOffOfflineMode = { clicks += "offline off" },
            )
        }
        composeRule.onNodeWithText(string(R.string.startup_catalog_offline_mode)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.retry)).assertDoesNotExist()
        composeRule.onNodeWithText(string(R.string.startup_turn_off_offline_mode)).performClick()
        assertEquals(listOf("offline off"), clicks)
    }

    @Test
    fun `otherwise it shows what went wrong and offers a retry`() {
        val clicks = mutableListOf<String>()
        composeRule.setContent {
            CatalogBootstrapErrorScreen(
                error = CatalogError.NETWORK,
                onRetry = { clicks += "retry" },
                onLogout = { clicks += "logout" },
            )
        }
        composeRule.onNodeWithText(string(R.string.error_network)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.startup_turn_off_offline_mode)).assertDoesNotExist()
        composeRule.onNodeWithText(string(R.string.retry)).performClick()
        assertEquals(listOf("retry"), clicks)
    }
}
