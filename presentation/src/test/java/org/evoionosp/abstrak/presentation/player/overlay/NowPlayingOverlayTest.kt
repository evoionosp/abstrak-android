package org.evoionosp.abstrak.presentation.player.overlay

import androidx.activity.ComponentActivity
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.domain.testing.testAudiobook
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakTheme
import org.evoionosp.abstrak.presentation.designsystem.theme.ThemePreference
import org.evoionosp.abstrak.presentation.player.MiniPlayer
import org.evoionosp.abstrak.presentation.player.gesture.SheetDragState
import org.evoionosp.abstrak.presentation.player.rememberMiniPlayerHeight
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

/** The player over the app's pages on their first frame, before anything has settled. */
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

    /** With a frame drawn between its movements, as on a phone, so the card has moved by the next one. */
    @Test
    fun `the mini player goes as far as the finger`() {
        composeRule.setContent {
            Overlay(rememberSheetDrag(), bottomInset = { 0.dp }) {
                Box(Modifier.fillMaxWidth().height(MINI_HEIGHT).testTag(MINI))
            }
        }
        composeRule.waitForIdle()

        fun mini() = composeRule.onNodeWithTag(MINI, useUnmergedTree = true).getUnclippedBoundsInRoot()

        fun drag(distance: Dp) {
            composeRule.onRoot().performTouchInput { moveBy(Offset(distance.toPx(), 0f)) }
            composeRule.waitForIdle()
        }
        val y = with(composeRule.density) { (mini().top + MINI_HEIGHT / 2).toPx() }
        composeRule.onRoot().performTouchInput { down(Offset(width * 0.3f, y)) }
        // a drag starts here, short of the distance that tells it from a tap
        drag(20.dp)
        val start = mini().left
        repeat(5) { drag(20.dp) }
        assertEquals((start + 100.dp).value, mini().left.value, 0.5f)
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
                    onDismissMini = {},
                    miniPlayer = { mini() },
                    fullPlayer = {},
                )
            }
        }
    }

    private companion object {
        const val MINI = "mini"
        val BAR_HEIGHT = 80.dp
        val MINI_HEIGHT = 64.dp
    }
}
