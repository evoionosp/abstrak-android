package org.evoionosp.abstrak.presentation.navigation

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigation.NavGraph
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import org.evoionosp.abstrak.presentation.bookdetails.BOOK_DETAILS_ARG_AUDIOBOOK_ID
import org.evoionosp.abstrak.presentation.bookdetails.BOOK_DETAILS_ARG_LIBRARY_ID
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The app's routes and page transitions, each page wiring its callbacks as AbstrakNavHost does, so taps arrive
 * during a transition or within one frame as they do on a slow phone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NavigationGuardTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var navController: NavHostController

    private fun showApp() {
        composeRule.setContent {
            val controller = rememberNavController()
            navController = controller
            // as AbstrakApp builds it, outside the destinations
            val onOpenAudiobook: (String) -> Unit = { id -> controller.navigate(bookDetailsRoute("lib-1", id)) }
            NavHost(
                navController = controller,
                startDestination = AppRoute.Home.route,
                enterTransition = { navEnterTransition(isPop = false, slideDistance = SLIDE) },
                exitTransition = { navExitTransition(isPop = false, slideDistance = SLIDE) },
                popEnterTransition = { navEnterTransition(isPop = true, slideDistance = SLIDE) },
                popExitTransition = { navExitTransition(isPop = true, slideDistance = SLIDE) },
            ) {
                composable(AppRoute.Home.route) {
                    val openAudiobook = onOpenAudiobook.dropUnlessResumed()
                    Page(HOME) {
                        Button(onClick = { openAudiobook("dune") }) { Text(BOOK) }
                        Button(onClick = dropUnlessResumed { controller.navigate(AppRoute.Preferences.route) }) {
                            Text(PREFERENCES)
                        }
                    }
                }
                composable(
                    route = AppRoute.BookDetails.route,
                    arguments =
                        listOf(
                            navArgument(BOOK_DETAILS_ARG_LIBRARY_ID) { type = NavType.StringType },
                            navArgument(BOOK_DETAILS_ARG_AUDIOBOOK_ID) { type = NavType.StringType },
                        ),
                ) {
                    Page(BOOK_DETAILS, onBack = dropUnlessResumed { controller.navigateBack() })
                }
                composable(AppRoute.Preferences.route) {
                    Page(PREFERENCES_PAGE, onBack = dropUnlessResumed { controller.navigateBack() }) {
                        Button(onClick = dropUnlessResumed { controller.navigate(AppRoute.Appearance.route) }) {
                            Text(APPEARANCE)
                        }
                    }
                }
                composable(AppRoute.Appearance.route) {
                    Page(APPEARANCE_PAGE, onBack = dropUnlessResumed { controller.navigateBack() })
                }
            }
        }
        composeRule.waitForIdle()
    }

    @Composable
    private fun Page(
        title: String,
        onBack: (() -> Unit)? = null,
        content: @Composable () -> Unit = {},
    ) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            onBack?.let { IconButton(onClick = it, modifier = Modifier.semantics { contentDescription = backFrom(title) }) {} }
            Text(title)
            content()
        }
    }

    private fun backFrom(page: String) = "Back from $page"

    private fun routes(): List<String?> =
        navController.currentBackStack.value
            .filterNot { it.destination is NavGraph }
            .map { it.destination.route }

    /** Opens [route] and lets its transition finish. */
    private fun open(route: String) {
        composeRule.runOnUiThread { navController.navigate(route) }
        composeRule.waitForIdle()
    }

    /** Taps with the frame clock stopped: both arrive before the next frame, as on a busy phone. */
    private fun inOneFrame(taps: () -> Unit) {
        composeRule.mainClock.autoAdvance = false
        taps()
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
    }

    @Test
    fun `a second Back while Book Details leaves doesn't pop Home too, so Home stays on screen`() {
        showApp()
        open(bookDetailsRoute("lib-1", "dune"))
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithContentDescription(backFrom(BOOK_DETAILS)).performClick()
        // the page is still sliding out, and still on top
        composeRule.mainClock.advanceTimeBy(150L)
        composeRule.onNodeWithContentDescription(backFrom(BOOK_DETAILS)).performClick()
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals(listOf(AppRoute.Home.route), routes())
        composeRule.onNodeWithText(HOME).assertIsDisplayed()
    }

    @Test
    fun `a second Back while a settings page leaves doesn't skip the page under it`() {
        showApp()
        open(AppRoute.Preferences.route)
        open(AppRoute.Appearance.route)
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithContentDescription(backFrom(APPEARANCE_PAGE)).performClick()
        composeRule.mainClock.advanceTimeBy(150L)
        // the leaving page lies over the one coming back, Back over Back
        composeRule.onNodeWithContentDescription(backFrom(APPEARANCE_PAGE)).performClick()
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals(listOf(AppRoute.Home.route, AppRoute.Preferences.route), routes())
        composeRule.onNodeWithText(PREFERENCES_PAGE).assertIsDisplayed()
    }

    @Test
    fun `two taps on a book in one frame open one Book Details`() {
        showApp()
        inOneFrame {
            composeRule.onNodeWithText(BOOK).performClick()
            composeRule.onNodeWithText(BOOK).performClick()
        }
        assertEquals(listOf(AppRoute.Home.route, AppRoute.BookDetails.route), routes())
    }

    @Test
    fun `two taps on a settings row in one frame open its page once`() {
        showApp()
        open(AppRoute.Preferences.route)
        inOneFrame {
            composeRule.onNodeWithText(APPEARANCE).performClick()
            composeRule.onNodeWithText(APPEARANCE).performClick()
        }
        assertEquals(listOf(AppRoute.Home.route, AppRoute.Preferences.route, AppRoute.Appearance.route), routes())
    }

    @Test
    fun `two taps on a profile sheet row, outside the pages, open its page once`() {
        showApp()
        composeRule.runOnUiThread {
            navController.navigateIfResumed(AppRoute.Preferences.route)
            navController.navigateIfResumed(AppRoute.Preferences.route)
        }
        composeRule.waitForIdle()
        assertEquals(listOf(AppRoute.Home.route, AppRoute.Preferences.route), routes())
    }

    @Test
    fun `Back never pops the start destination`() {
        showApp()
        composeRule.runOnUiThread { navController.navigateBack() }
        composeRule.waitForIdle()
        assertEquals(listOf(AppRoute.Home.route), routes())
        composeRule.onNodeWithText(HOME).assertIsDisplayed()
    }

    private companion object {
        const val SLIDE = 90
        const val HOME = "Home page"
        const val BOOK = "Dune"
        const val BOOK_DETAILS = "Book Details page"
        const val PREFERENCES = "Preferences"
        const val PREFERENCES_PAGE = "Preferences page"
        const val APPEARANCE = "Appearance"
        const val APPEARANCE_PAGE = "Appearance page"
    }
}
