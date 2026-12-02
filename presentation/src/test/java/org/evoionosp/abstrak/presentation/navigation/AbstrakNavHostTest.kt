package org.evoionosp.abstrak.presentation.navigation

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakTheme
import org.evoionosp.abstrak.presentation.designsystem.theme.ThemePreference
import org.evoionosp.abstrak.presentation.settings.SettingsUiState
import org.evoionosp.abstrak.presentation.splash.SplashUiState
import org.evoionosp.abstrak.presentation.splash.StartupState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The app's own NavHost, on the pages that need no view model: the startup error and Appearance. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "h1000dp")
class AbstrakNavHostTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var navController: NavHostController

    private fun string(id: Int) = composeRule.activity.getString(id)

    private fun showStartupError() {
        composeRule.setContent {
            AbstrakTheme(themePreference = ThemePreference.LIGHT, animateColors = false) {
                val controller = rememberNavController()
                navController = controller
                AbstrakNavHost(
                    navController = controller,
                    startDestination = AppRoute.CatalogError.route,
                    splashState =
                        SplashUiState(startup = StartupState.CatalogLoadError(SESSION, CatalogError.NETWORK)),
                    settingsState = SettingsUiState(isLoaded = true),
                    contentPadding = PaddingValues(),
                    miniTrailPadding = 0.dp,
                    onRetryCatalogBootstrap = {},
                    onTurnOffOfflineMode = {},
                    onLogout = {},
                    onAppearanceAction = {},
                    onOpenAudiobook = {},
                    onOpenPlayer = {},
                )
            }
        }
        composeRule.waitForIdle()
    }

    private fun routes(): List<String?> =
        navController.currentBackStack.value
            .filterNot { it.destination is NavGraph }
            .map { it.destination.route }

    @Test
    fun `a second Back while a page above the start destination leaves keeps the start destination on screen`() {
        showStartupError()
        composeRule.runOnUiThread { navController.navigate(AppRoute.Appearance.route) }
        composeRule.waitForIdle()
        val back = string(R.string.preferences_back)
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithContentDescription(back).performClick()
        // Appearance is still sliding out, on top, and its Back still takes taps
        composeRule.mainClock.advanceTimeBy(150L)
        composeRule.onNodeWithContentDescription(back).performClick()
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals(listOf(AppRoute.CatalogError.route), routes())
        composeRule.onNodeWithText(string(R.string.startup_catalog_error_title)).assertIsDisplayed()
    }

    private companion object {
        val SESSION =
            LoginSession(
                accessToken = "token",
                refreshToken = null,
                userId = "user-1",
                username = "reader",
                baseUrl = "https://abs.example.com",
            )
    }
}
