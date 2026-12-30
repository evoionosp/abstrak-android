package org.evoionosp.abstrak.presentation.ui.nowplaying
import android.content.res.Configuration
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The larger, end pane's share of a landscape page, which the mini player keeps to over every page. */
internal const val END_PANE_FRACTION = 0.58f

/** The narrowest phone's width, under which the mini player's lines have next to no room beside its buttons. */
private val MIN_PANE_WIDTH = 320.dp

/**
 * Whether the mini player keeps to the end pane: in landscape, unless that's narrower than any phone, as in half of a
 * split screen. There it takes the whole width, as in portrait.
 */
@Composable
internal fun miniPlayerKeepsToEndPane(): Boolean {
    val window = LocalWindowInfo.current.containerSize
    val windowWidth = with(LocalDensity.current) { window.width.toDp() }
    return LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE &&
        windowWidth * END_PANE_FRACTION >= MIN_PANE_WIDTH
}

/**
 * What the mini player's pane leaves at the sides of a window [windowWidth] wide, divided as Book Details divides its
 * panes: clear of navigation buttons at a side of the screen.
 */
@Composable
internal fun miniPlayerPanePadding(windowWidth: Dp): PaddingValues {
    val navigationBars = WindowInsets.navigationBars.asPaddingValues()
    val barStart = navigationBars.calculateStartPadding(LocalLayoutDirection.current)
    val barEnd = navigationBars.calculateEndPadding(LocalLayoutDirection.current)
    val paneFraction = if (miniPlayerKeepsToEndPane()) END_PANE_FRACTION else 1f
    return PaddingValues(start = barStart + (windowWidth - barStart - barEnd) * (1f - paneFraction), end = barEnd)
}
