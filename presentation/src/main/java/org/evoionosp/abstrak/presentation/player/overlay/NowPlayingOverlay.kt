package org.evoionosp.abstrak.presentation.player.overlay
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import kotlin.math.abs
import kotlin.math.roundToInt
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.player.gesture.MiniSwipeState
import org.evoionosp.abstrak.presentation.player.gesture.SheetDragState
import org.evoionosp.abstrak.presentation.player.gesture.miniSwipeGesture
import org.evoionosp.abstrak.presentation.player.gesture.sheetDragGesture
import org.evoionosp.abstrak.presentation.player.theme.PlayerTheme
import org.evoionosp.abstrak.presentation.player.theme.rememberPlayerColorScheme
import org.evoionosp.abstrak.presentation.ui.nowplaying.miniPlayerPanePadding

@Composable
internal fun NowPlayingOverlay(
    targetExpanded: Boolean,
    sheetDrag: SheetDragState,
    playingAudiobook: Audiobook?,
    themeFromCover: Boolean,
    /** Read as the sheet is laid out, so the mini player sits above what was measured in the same pass. */
    bottomInset: () -> Dp,
    /** The mini player's height, known before it's measured, so the sheet lays it out on its first frame. */
    miniHeight: Dp,
    onMinimize: () -> Unit,
    onExpandMini: () -> Unit,
    onDismissMini: () -> Unit,
    miniPlayer: @Composable (Audiobook) -> Unit,
    fullPlayer: @Composable (Audiobook) -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentOnMinimize by rememberUpdatedState(onMinimize)
    val currentOnExpandMini by rememberUpdatedState(onExpandMini)
    val currentOnDismissMini by rememberUpdatedState(onDismissMini)
    val notCollapsed by remember(sheetDrag) {
        derivedStateOf { sheetDrag.expansionFraction > 0f }
    }
    SheetBackHandler(open = playingAudiobook != null && (targetExpanded || notCollapsed)) {
        currentOnMinimize()
    }
    if (playingAudiobook == null) return
    PlayerTheme(colorScheme = rememberPlayerColorScheme(playingAudiobook, themeFromCover)) {
        BoxWithConstraints(modifier = modifier.fillMaxSize()) {
            val density = LocalDensity.current
            val screen = constraints
            val miniPane = miniPlayerPanePadding(maxWidth)
            val miniPaneStart = miniPane.calculateStartPadding(LocalLayoutDirection.current)
            val miniPaneEnd = miniPane.calculateEndPadding(LocalLayoutDirection.current)
            val metrics =
                with(density) {
                    SheetMorphMetrics(
                        maxHeightPx = screen.maxHeight.toFloat(),
                        miniHeightPx = miniHeight.toPx(),
                        bottomInsetPx = (bottomInset() + MINI_BOTTOM_GAP).toPx(),
                        miniStartPaddingPx = (miniPaneStart + MINI_SIDE_PADDING).toPx(),
                        miniEndPaddingPx = (miniPaneEnd + MINI_SIDE_PADDING).toPx(),
                        miniCornerRadiusPx = MINI_CORNER_RADIUS.toPx(),
                        miniShadowElevationPx = MINI_SHADOW_ELEVATION.toPx(),
                        parallaxDistancePx = FULL_PARALLAX_DISTANCE.toPx(),
                    )
                }
            // the collapsed sheet needs no travel, so the mini player draws on the first frame
            LaunchedEffect(metrics.collapsedTopPx) {
                sheetDrag.onTravelKnown(metrics.collapsedTopPx)
            }
            val showMini by remember(sheetDrag) {
                derivedStateOf { sheetDrag.expansionFraction < MINI_VISIBLE_BELOW_FRACTION }
            }
            val showFull by remember(sheetDrag) {
                derivedStateOf { sheetDrag.expansionFraction > FULL_VISIBLE_ABOVE_FRACTION }
            }
            val miniTappable by remember(sheetDrag) {
                derivedStateOf { sheetDrag.expansionFraction < MINI_TAP_BELOW_FRACTION }
            }
            val miniSwipeEnabled by remember(sheetDrag) {
                derivedStateOf { sheetDrag.expansionFraction == 0f }
            }
            val miniSwipeScope = rememberCoroutineScope()
            val miniSwipe = remember { MiniSwipeState(miniSwipeScope) { currentOnDismissMini() } }
            // as far as takes the mini player off the screen
            val miniSwipeDistancePx = screen.maxWidth - with(density) { miniPaneStart.toPx() }
            val dismissLabel = stringResource(R.string.now_playing_dismiss)
            val outlineColor = MaterialTheme.colorScheme.outlineVariant
            val outlineWidthPx = with(density) { MINI_OUTLINE_WIDTH.toPx() }
            val geometry = { sheetMorphGeometry(sheetDrag.expansionFraction, metrics) }
            Box(
                modifier =
                    Modifier
                        .layout { measurable, constraints ->
                            val g = geometry()
                            val startPx = g.startPaddingPx.roundToInt()
                            val endPx = g.endPaddingPx.roundToInt()
                            val placeable =
                                measurable.measure(
                                    Constraints.fixed(
                                        width = (constraints.maxWidth - startPx - endPx).coerceAtLeast(0),
                                        height = g.cardHeightPx.roundToInt(),
                                    ),
                                )
                            layout(constraints.maxWidth, constraints.maxHeight) {
                                placeable.placeRelative(startPx, g.cardTopPx.roundToInt())
                            }
                        }
                        // outside the layer they move: a drag measured from the moving card loses half its way
                        .sheetDragGesture(sheetDrag)
                        .miniSwipeGesture(miniSwipe, enabled = miniSwipeEnabled, distancePx = miniSwipeDistancePx)
                        .graphicsLayer {
                            val g = geometry()
                            translationY = -sheetDrag.overshootPx
                            translationX = miniSwipe.offsetPx
                            alpha = (1f - abs(miniSwipe.offsetPx) / miniSwipeDistancePx).coerceIn(0f, 1f)
                            shadowElevation = g.shadowElevationPx
                            shape = RoundedCornerShape(g.cornerRadiusPx)
                            clip = true
                        }.background(MaterialTheme.colorScheme.surface)
                        .drawWithContent {
                            drawContent()
                            val g = geometry()
                            if (g.outlineAlpha > 0f) {
                                val inset = outlineWidthPx / 2
                                drawRoundRect(
                                    color = outlineColor,
                                    topLeft = Offset(inset, inset),
                                    size = Size(size.width - outlineWidthPx, size.height - outlineWidthPx),
                                    cornerRadius = CornerRadius((g.cornerRadiusPx - inset).coerceAtLeast(0f)),
                                    alpha = g.outlineAlpha,
                                    style = Stroke(width = outlineWidthPx),
                                )
                            }
                        }.semantics { isTraversalGroup = true },
            ) {
                CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                    if (showFull) {
                        Box(
                            modifier =
                                Modifier
                                    // laid out once, as it fills the screen: the card uncovers it as it widens
                                    .layout { measurable, card ->
                                        val placeable =
                                            measurable.measure(Constraints.fixed(screen.maxWidth, screen.maxHeight))
                                        layout(card.maxWidth, card.maxHeight) {
                                            placeable.placeRelative(
                                                x = -geometry().startPaddingPx.roundToInt(),
                                                y = (card.maxHeight - placeable.height) / 2,
                                            )
                                        }
                                    }.graphicsLayer {
                                        val g = geometry()
                                        alpha = g.fullAlpha
                                        translationY = g.parallaxPx
                                    },
                        ) {
                            fullPlayer(playingAudiobook)
                        }
                    }
                    if (showMini) {
                        Box(
                            modifier =
                                Modifier
                                    .align(Alignment.TopCenter)
                                    .fillMaxWidth()
                                    .height(miniHeight)
                                    .graphicsLayer { alpha = geometry().miniAlpha }
                                    .clickable(
                                        enabled = miniTappable,
                                        role = Role.Button,
                                        onClick = { currentOnExpandMini() },
                                    ).semantics {
                                        customActions =
                                            listOf(
                                                CustomAccessibilityAction(dismissLabel) {
                                                    currentOnDismissMini()
                                                    true
                                                },
                                            )
                                    },
                        ) {
                            miniPlayer(playingAudiobook)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SheetBackHandler(
    open: Boolean,
    onMinimize: () -> Unit,
) {
    if (open) BackHandler(onBack = onMinimize)
}
