package org.evoionosp.abstrak.presentation.player.overlay

import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.evoionosp.abstrak.domain.testing.testAudiobook
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakTheme
import org.evoionosp.abstrak.presentation.designsystem.theme.ThemePreference
import org.evoionosp.abstrak.presentation.player.MiniPlayer
import org.evoionosp.abstrak.presentation.player.gesture.SheetDragState
import org.evoionosp.abstrak.presentation.player.rememberMiniPlayerHeight
import org.evoionosp.abstrak.presentation.testing.assertDpEquals
import org.evoionosp.abstrak.presentation.testing.assertShowsWhole
import org.evoionosp.abstrak.presentation.testing.textLayout
import org.evoionosp.abstrak.presentation.ui.image.LocalAccessToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The player over the app's pages: on their first frame, before anything has settled, and where the mini player sits. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NowPlayingOverlayTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val book = testAudiobook().copy(coverUrl = "")

    @Test
    fun `the mini player draws on the first frame, before the sheet has measured how far it travels`() {
        var miniDrawn = false
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            Overlay(rememberSheetDrag(), bottomInset = { 0.dp }) {
                SideEffect { miniDrawn = true }
                Box(Modifier.fillMaxWidth().height(MINI_HEIGHT))
            }
        }
        composeRule.waitForIdle()
        // not a frame since the first
        assertTrue(miniDrawn)
    }

    @Test
    fun `from the first frame, the mini player sits above the bottom bar measured in the same layout pass`() {
        var rootHeight = 0
        val miniBottoms = mutableListOf<Float>()
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            val sheetDrag = rememberSheetDrag()
            var bottomInset by remember { mutableStateOf(0.dp) }
            Box(Modifier.fillMaxSize().onGloballyPositioned { rootHeight = it.size.height }) {
                // as the app shell has it: the bar's height comes from the page's own layout
                Scaffold(
                    bottomBar = { Box(Modifier.fillMaxWidth().height(BAR_HEIGHT)) },
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                ) { padding ->
                    bottomInset = padding.calculateBottomPadding()
                }
                Overlay(sheetDrag, bottomInset = { bottomInset }) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(MINI_HEIGHT)
                            .onGloballyPositioned { miniBottoms += it.boundsInRoot().bottom },
                    )
                }
            }
        }
        composeRule.waitForIdle()
        val aboveBar = rootHeight - with(composeRule.density) { (BAR_HEIGHT + MINI_BOTTOM_GAP).toPx() }
        assertEquals(aboveBar, miniBottoms.first(), 1f)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xxhdpi", fontScale = 2f)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `at twice the text size, the mini player is tall enough for both its lines, from its first frame`() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            Overlay(rememberSheetDrag(), bottomInset = { 0.dp }, miniHeight = rememberMiniPlayerHeight()) {
                MiniPlayer(
                    audiobook = book,
                    chapterTitle = "The Fox",
                    isPlaying = false,
                    isLoading = false,
                    skipBackwardSeconds = 10,
                    skipForwardSeconds = 30,
                    onAction = {},
                )
            }
        }
        composeRule.waitForIdle()
        val bookLine = composeRule.activity.getString(R.string.now_playing_mini_subtitle, book.title, book.author)
        listOf("The Fox", bookLine).forEach { line ->
            val node = composeRule.onNodeWithText(line, useUnmergedTree = true)
            node.assertShowsWhole(line)
            val height = node.fetchSemanticsNode().size.height
            assertTrue("$line is $height px tall, for a line of text", node.textLayout().getLineBottom(0) <= height + 0.5f)
        }
    }

    @Test
    @Config(qualifiers = LANDSCAPE)
    fun `in landscape the mini player keeps to the larger pane, at the end of the screen`() {
        showOverPage()
        assertMiniSpans(from = window.width * SMALLER_PANE, to = window.width)
    }

    @Test
    @Config(qualifiers = LANDSCAPE)
    fun `in landscape, navigation buttons at either side take their room before the panes share the rest`() {
        showOverPage()
        val panes = window.width - NAVIGATION_BUTTONS
        showNavigationButtons(right = NAVIGATION_BUTTONS)
        assertMiniSpans(from = panes * SMALLER_PANE, to = panes)
        showNavigationButtons(left = NAVIGATION_BUTTONS)
        assertMiniSpans(from = NAVIGATION_BUTTONS + panes * SMALLER_PANE, to = window.width)
    }

    @Test
    @Config(qualifiers = LANDSCAPE)
    fun `in landscape, read from right to left, the larger pane is on the left`() {
        showOverPage(layoutDirection = LayoutDirection.Rtl)
        assertMiniSpans(from = 0.dp, to = window.width * LARGER_PANE)
    }

    @Test
    @Config(qualifiers = "w411dp-h914dp-port-xxhdpi")
    fun `in portrait the mini player spans the screen`() {
        showOverPage()
        assertMiniSpans(from = 0.dp, to = window.width)
    }

    /** Its larger pane, narrower than any phone, would leave the mini player's lines next to no room. */
    @Test
    @Config(qualifiers = "w452dp-h411dp-land-xxhdpi")
    fun `in half of a split screen in landscape the mini player spans the window`() {
        showOverPage()
        assertMiniSpans(from = 0.dp, to = window.width)
    }

    @Test
    @Config(qualifiers = LANDSCAPE)
    fun `the page beside the mini player takes taps`() {
        var pageTaps = 0
        showOverPage(onPageTap = { pageTaps++ })
        val y = with(composeRule.density) { (mini().top + MINI_HEIGHT / 2).toPx() }
        composeRule.onRoot().performTouchInput { click(Offset(width * 0.2f, y)) }
        composeRule.waitForIdle()
        assertEquals(1, pageTaps)
    }

    /** Laid out anew at each width of the card, its cover and buttons would shift all the way up. */
    @Test
    @Config(qualifiers = LANDSCAPE)
    fun `as the card opens out from its pane, the full player is where the open player has it`() {
        lateinit var sheetDrag: SheetDragState
        showOverPage(onSheetDrag = { sheetDrag = it })
        listOf(0.3f, 0.6f, 1f).forEach { opened ->
            composeRule.runOnUiThread { while (sheetDrag.expansionFraction < opened) sheetDrag.dragBy(-1f) }
            composeRule.waitForIdle()
            val full = composeRule.onNodeWithTag(FULL, useUnmergedTree = true).getUnclippedBoundsInRoot()
            assertDpEquals("The full player's left, $opened open", 0.dp, full.left)
            assertDpEquals("The full player's right, $opened open", window.width, full.right)
        }
    }

    /** With a frame drawn between its movements, as on a phone, so the card has moved by the next one. */
    @Test
    fun `the mini player goes as far as the finger`() {
        showOverPage()
        val y = with(composeRule.density) { (mini().top + MINI_HEIGHT / 2).toPx() }

        fun drag(distance: Dp) {
            composeRule.onRoot().performTouchInput { moveBy(Offset(distance.toPx(), 0f)) }
            composeRule.waitForIdle()
        }
        composeRule.onRoot().performTouchInput { down(Offset(width * 0.3f, y)) }
        // a drag starts here, short of the distance that tells it from a tap
        drag(20.dp)
        val start = mini().left
        repeat(5) { drag(20.dp) }
        assertDpEquals("The mini player's left, 100 dp on", start + 100.dp, mini().left)
    }

    /** A slow swipe: a fling goes at any length. Of the screen's width, this one would be too short. */
    @Test
    @Config(qualifiers = LANDSCAPE)
    fun `a swipe half as long as the mini player's pane stops the book`() {
        var dismissals = 0
        showOverPage(onDismissMini = { dismissals++ })
        val steps = (window.width * LARGER_PANE / 2 / SWIPE_STEP).toInt()
        composeRule.onNodeWithTag(MINI, useUnmergedTree = true).performTouchInput {
            down(centerLeft)
            repeat(steps) { moveBy(Offset(SWIPE_STEP.toPx(), 0f), delayMillis = 100L) }
            up()
        }
        composeRule.waitForIdle()
        assertEquals(1, dismissals)
    }

    private lateinit var view: View

    private val window get() = composeRule.onRoot().getUnclippedBoundsInRoot()

    private fun mini() = composeRule.onNodeWithTag(MINI, useUnmergedTree = true).getUnclippedBoundsInRoot()

    private fun assertMiniSpans(
        from: Dp,
        to: Dp,
    ) {
        val mini = mini()
        assertDpEquals("The mini player's left", from + MINI_SIDE_PADDING, mini.left)
        assertDpEquals("The mini player's right", to - MINI_SIDE_PADDING, mini.right)
    }

    private fun showOverPage(
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
        onPageTap: () -> Unit = {},
        onSheetDrag: (SheetDragState) -> Unit = {},
        onDismissMini: () -> Unit = {},
    ) {
        composeRule.setContent {
            view = LocalView.current
            CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
                Box(Modifier.fillMaxSize().clickable(onClick = onPageTap))
                Overlay(rememberSheetDrag().also(onSheetDrag), bottomInset = { 0.dp }, onDismissMini = onDismissMini) {
                    Box(Modifier.fillMaxWidth().height(MINI_HEIGHT).testTag(MINI))
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun showNavigationButtons(
        left: Dp = 0.dp,
        right: Dp = 0.dp,
    ) {
        val bars = with(composeRule.density) { Insets.of(left.roundToPx(), 0, right.roundToPx(), 0) }
        val insets = WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.navigationBars(), bars).build()
        composeRule.runOnUiThread { ViewCompat.dispatchApplyWindowInsets(view, insets) }
        composeRule.waitForIdle()
    }

    @Composable
    private fun rememberSheetDrag(): SheetDragState {
        val scope = rememberCoroutineScope()
        return remember { SheetDragState(scope = scope, onCollapsed = {}, onExpanded = {}) }
    }

    @Composable
    private fun Overlay(
        sheetDrag: SheetDragState,
        bottomInset: () -> Dp,
        miniHeight: Dp = MINI_HEIGHT,
        onDismissMini: () -> Unit = {},
        mini: @Composable () -> Unit,
    ) {
        AbstrakTheme(themePreference = ThemePreference.LIGHT, animateColors = false) {
            CompositionLocalProvider(LocalAccessToken provides "") {
                NowPlayingOverlay(
                    targetExpanded = false,
                    sheetDrag = sheetDrag,
                    playingAudiobook = book,
                    themeFromCover = false,
                    bottomInset = bottomInset,
                    miniHeight = miniHeight,
                    onMinimize = {},
                    onExpandMini = {},
                    onDismissMini = onDismissMini,
                    miniPlayer = { mini() },
                    fullPlayer = { Box(Modifier.fillMaxSize().testTag(FULL)) },
                )
            }
        }
    }

    private companion object {
        const val LANDSCAPE = "w914dp-h411dp-land-xxhdpi"
        const val MINI = "mini"
        const val FULL = "full"
        const val SMALLER_PANE = 0.42f
        const val LARGER_PANE = 0.58f
        val BAR_HEIGHT = 80.dp
        val MINI_HEIGHT = 64.dp
        val NAVIGATION_BUTTONS = 48.dp
        val SWIPE_STEP = 10.dp
    }
}
