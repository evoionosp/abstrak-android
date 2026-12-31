package org.evoionosp.abstrak.presentation.navigation
import android.content.Context
import android.graphics.Typeface
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.font.AndroidFont
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontLoadingStrategy
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.player.gesture.SheetDragState
import org.evoionosp.abstrak.presentation.testing.assertShowsWhole
import org.evoionosp.abstrak.presentation.testing.textLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The root tabs' labels: one line each, whole, all at one size, never smaller than at 100 % text. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class RootNavigationBarTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    @Config(qualifiers = "w411dp-h891dp-xxhdpi", fontScale = 2f)
    fun `at twice the text size the labels are one line each, whole and at one size`() = assertLabels()

    @Test
    @Config(qualifiers = "w360dp-h780dp-xxhdpi", fontScale = 2f)
    fun `on a narrow phone at twice the text size the labels are one line each, whole and at one size`() = assertLabels()

    @Test
    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    fun `at 100 percent text the labels keep their size`() = assertLabels(atDefaultScale = true)

    @Test
    @Config(qualifiers = "w360dp-h780dp-xxhdpi", fontScale = 2f)
    fun `the labels are sized again once the app's font has loaded, wider than the one standing in for it`() {
        val loaded = CompletableDeferred<Unit>()
        val font = FontFamily(SlowFont(loaded))
        composeRule.setContent {
            val scope = rememberCoroutineScope()
            val sheetDrag = remember { SheetDragState(scope = scope, onCollapsed = {}, onExpanded = {}) }
            val typography = MaterialTheme.typography
            MaterialTheme(typography = typography.copy(labelMedium = typography.labelMedium.copy(fontFamily = font))) {
                RootNavigationBottomBar(
                    navController = rememberNavController(),
                    currentRoute = AppRoute.Home.route,
                    sheetDrag = sheetDrag,
                )
            }
        }
        composeRule.waitForIdle()
        loaded.complete(Unit)
        val downloads = composeRule.activity.getString(R.string.root_downloads)
        composeRule.waitUntil(timeoutMillis = 5_000) {
            // each look lets the main thread run, where the font's load carries on
            composeRule.onNodeWithText(downloads, useUnmergedTree = true).assertExists()
            typefaceLoads.get() > 0
        }
        composeRule.waitForIdle()
        rootNavItems.forEach { item ->
            val label = composeRule.activity.getString(item.labelResId)
            val layout = composeRule.onNodeWithText(label, useUnmergedTree = true).textLayout()
            assertEquals("$label's lines", 1, layout.lineCount)
            assertFalse("$label ends in an ellipsis", layout.isLineEllipsized(0))
        }
    }

    @Test
    fun `a tap on a different tab waits for the transition to end`() {
        lateinit var controller: NavHostController
        composeRule.setContent {
            controller = rememberNavController()
            val scope = rememberCoroutineScope()
            val sheetDrag = remember { SheetDragState(scope = scope, onCollapsed = {}, onExpanded = {}) }
            val entry = controller.currentBackStackEntryAsState().value
            Column {
                NavHost(controller, startDestination = AppRoute.Home.route, modifier = Modifier.weight(1f)) {
                    rootNavItems.forEach { item -> composable(item.route.route) {} }
                }
                RootNavigationBottomBar(controller, entry?.destination?.route, sheetDrag)
            }
        }
        composeRule.waitForIdle()
        val library = composeRule.onNodeWithText(composeRule.activity.getString(R.string.root_library))
        val search = composeRule.onNodeWithText(composeRule.activity.getString(R.string.root_search))
        composeRule.mainClock.autoAdvance = false
        library.performClick()
        search.performClick()
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals(AppRoute.Library.route, controller.currentDestination?.route)
        search.performClick()
        composeRule.waitForIdle()
        assertEquals(AppRoute.Search.route, controller.currentDestination?.route)
    }

    /** A font that loads only once [loaded] completes, as a downloadable font does: monospace, wider than the default. */
    private inner class SlowFont(
        loaded: CompletableDeferred<Unit>,
    ) : AndroidFont(
            loadingStrategy = FontLoadingStrategy.Async,
            typefaceLoader =
                object : TypefaceLoader {
                    override fun loadBlocking(
                        context: Context,
                        font: AndroidFont,
                    ): Typeface? = null

                    override suspend fun awaitLoad(
                        context: Context,
                        font: AndroidFont,
                    ): Typeface {
                        loaded.await()
                        typefaceLoads.incrementAndGet()
                        return Typeface.MONOSPACE
                    }
                },
            variationSettings = FontVariation.Settings(),
        ) {
        override val weight: FontWeight = FontWeight.Normal
        override val style: FontStyle = FontStyle.Normal
    }

    private val typefaceLoads = AtomicInteger()

    private fun assertLabels(atDefaultScale: Boolean = false) {
        var labelSize = 0f
        composeRule.setContent {
            val scope = rememberCoroutineScope()
            val sheetDrag = remember { SheetDragState(scope = scope, onCollapsed = {}, onExpanded = {}) }
            labelSize = MaterialTheme.typography.labelMedium.fontSize.value
            RootNavigationBottomBar(
                navController = rememberNavController(),
                currentRoute = AppRoute.Home.route,
                sheetDrag = sheetDrag,
            )
        }
        composeRule.waitForIdle()
        val sizes =
            rootNavItems.map { item ->
                val label = composeRule.activity.getString(item.labelResId)
                val node = composeRule.onNodeWithText(label, useUnmergedTree = true)
                node.assertShowsWhole(label)
                val layout = node.textLayout()
                assertEquals("$label's lines", 1, layout.lineCount)
                assertFalse("$label ends in an ellipsis", layout.isLineEllipsized(0))
                layout.layoutInput.style.fontSize
            }
        assertEquals("one size for every label: $sizes", 1, sizes.distinct().size)
        val size = sizes.first()
        // drawn no smaller than at 100 %
        val drawn = with(composeRule.density) { size.toPx() }
        assertTrue("drawn at $drawn px", drawn >= with(composeRule.density) { labelSize.dp.toPx() } - 0.5f)
        if (atDefaultScale) assertEquals(labelSize, size.value, 0f)
    }
}
