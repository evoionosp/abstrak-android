package org.evoionosp.abstrak.presentation.splash

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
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
        // the phone is online, so it's the server that didn't answer
        composeRule.onNodeWithText(string(R.string.error_server_unreachable)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.startup_turn_off_offline_mode)).assertDoesNotExist()
        composeRule.onNodeWithText(string(R.string.retry)).performClick()
        assertEquals(listOf("retry"), clicks)
    }

    @Test
    fun `Log out asks first, as Profile's does, and logs out only once confirmed`() {
        val clicks = mutableListOf<String>()
        composeRule.setContent {
            CatalogBootstrapErrorRoute(
                error = CatalogError.NETWORK,
                onRetry = { clicks += "retry" },
                onLogout = { clicks += "logout" },
            )
        }
        composeRule.onNodeWithText(string(R.string.preferences_logout)).performClick()
        composeRule.onNodeWithText(string(R.string.logout_confirm_title)).assertIsDisplayed()
        assertEquals(emptyList<String>(), clicks)
        composeRule.onNode(hasText(string(R.string.preferences_logout)) and hasAnyAncestor(isDialog())).performClick()
        assertEquals(listOf("logout"), clicks)
    }

    @Test
    fun `while the library loads, Retry says so and nothing can be tapped`() {
        val clicks = mutableListOf<String>()
        composeRule.setContent {
            CatalogBootstrapErrorScreen(
                error = CatalogError.NETWORK,
                onRetry = { clicks += "retry" },
                onLogout = { clicks += "logout" },
                isLoadingCatalog = true,
            )
        }
        composeRule.onNode(hasText(string(R.string.loading)) and hasClickAction()).assertIsNotEnabled()
        composeRule.onNodeWithText(string(R.string.preferences_logout)).assertIsNotEnabled()
        composeRule.onNodeWithText(string(R.string.loading)).performClick()
        assertEquals(emptyList<String>(), clicks)
    }

    @Test
    fun `while it logs out, the confirmation shows it, named for TalkBack, and can't be closed`() {
        var loggingOut by mutableStateOf(false)
        composeRule.setContent {
            CatalogBootstrapErrorRoute(
                error = CatalogError.NETWORK,
                onRetry = {},
                onLogout = { loggingOut = true },
                isLoggingOut = loggingOut,
            )
        }
        val logOut = string(R.string.preferences_logout)
        composeRule.onNodeWithText(logOut).performClick()
        composeRule.onNode(hasText(logOut) and hasAnyAncestor(isDialog())).performClick()
        composeRule.onNode(hasContentDescription(logOut) and hasAnyAncestor(isDialog()), useUnmergedTree = true).assertExists()
        composeRule.onNode(hasClickAction() and hasAnyAncestor(isDialog()) and hasText(string(R.string.cancel))).assertIsNotEnabled()
        composeRule.onNode(hasText(logOut) and hasClickAction() and !hasAnyAncestor(isDialog())).assertIsNotEnabled()
    }
}
