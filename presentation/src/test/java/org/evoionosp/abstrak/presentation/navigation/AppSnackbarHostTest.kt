package org.evoionosp.abstrak.presentation.navigation
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.domain.testing.testAudiobook
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakTheme
import org.evoionosp.abstrak.presentation.designsystem.theme.ThemePreference
import org.evoionosp.abstrak.presentation.player.gesture.SheetDragState
import org.evoionosp.abstrak.presentation.player.overlay.MINI_SIDE_PADDING
import org.evoionosp.abstrak.presentation.player.overlay.NowPlayingOverlay
import org.evoionosp.abstrak.presentation.ui.image.LocalAccessToken
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppSnackbarHostTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    @Config(qualifiers = LANDSCAPE)
    fun `in landscape a snackbar over the mini player keeps to its pane`() {
        show(overMiniPlayer = true)
        assertInMiniPlayersPane()
    }

    @Test
    @Config(qualifiers = LANDSCAPE)
    fun `in landscape, read from right to left, it keeps to the pane on the left`() {
        show(overMiniPlayer = true, layoutDirection = LayoutDirection.Rtl)
        assertInMiniPlayersPane()
        assertEquals(0f, snackbar().left.value, 1f)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    fun `in portrait it spans the screen, as the mini player does`() {
        show(overMiniPlayer = true)
        assertInMiniPlayersPane()
    }

    @Test
    @Config(qualifiers = LANDSCAPE)
    fun `with no mini player under it, it sits in the middle of the screen`() {
        show(overMiniPlayer = false)
        val window = composeRule.onRoot().getUnclippedBoundsInRoot()
        assertEquals(snackbar().left.value, (window.right - snackbar().right).value, 1f)
    }

    private fun assertInMiniPlayersPane() {
        val mini = composeRule.onNodeWithTag(MINI, useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertEquals("left", (mini.left - MINI_SIDE_PADDING).value, snackbar().left.value, 1f)
        assertEquals("right", (mini.right + MINI_SIDE_PADDING).value, snackbar().right.value, 1f)
        assertEquals("above it", mini.top.value, snackbar().bottom.value, 1f)
    }

    /** With the space around it, as far as the pane it's in. */
    private fun snackbar() =
        composeRule
            .onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion))
            .getUnclippedBoundsInRoot()

    private fun show(
        overMiniPlayer: Boolean,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    ) {
        composeRule.setContent {
            val hostState = remember { SnackbarHostState() }
            val scope = rememberCoroutineScope()
            LaunchedEffect(Unit) { hostState.showSnackbar("Saved", duration = SnackbarDuration.Indefinite) }
            AbstrakTheme(themePreference = ThemePreference.LIGHT, animateColors = false) {
                CompositionLocalProvider(LocalLayoutDirection provides layoutDirection, LocalAccessToken provides "") {
                    NowPlayingOverlay(
                        targetExpanded = false,
                        sheetDrag = remember { SheetDragState(scope = scope, onCollapsed = {}, onExpanded = {}) },
                        playingAudiobook = testAudiobook().copy(coverUrl = ""),
                        themeFromCover = false,
                        bottomInset = { 0.dp },
                        miniHeight = MINI_HEIGHT,
                        onMinimize = {},
                        onExpandMini = {},
                        onDismissMini = {},
                        miniPlayer = { Box(Modifier.fillMaxWidth().height(MINI_HEIGHT).testTag(MINI)) },
                        fullPlayer = {},
                    )
                    AppSnackbarHost(hostState = hostState, bottomInset = ABOVE_MINI, overMiniPlayer = overMiniPlayer)
                }
            }
        }
        composeRule.waitForIdle()
    }

    private companion object {
        const val LANDSCAPE = "w891dp-h411dp-land-xxhdpi"
        const val MINI = "mini"
        val MINI_HEIGHT = 64.dp

        /** The mini player and the gap under it. */
        val ABOVE_MINI: Dp = 72.dp
    }
}
