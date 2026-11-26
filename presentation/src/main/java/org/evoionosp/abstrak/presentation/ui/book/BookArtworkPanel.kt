package org.evoionosp.abstrak.presentation.ui.book
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakShapes

/**
 * The cover, the book's progress under it, and its title. Given a [restingCoverSize], the cover
 * shows at that size while the book is paused and grows to fill its space while [isPlaying],
 * animating between the two; the progress bar keeps to its edge, the title stays put.
 */
@Composable
fun BookArtworkPanel(
    coverUrl: String,
    title: String,
    author: String,
    progress: Float,
    modifier: Modifier = Modifier,
    showProgress: Boolean = true,
    titleSpacing: Dp = 16.dp,
    isPlaying: Boolean = true,
    restingCoverSize: Dp? = null,
    onTitleClick: (() -> Unit)? = null,
) {
    var coverWidthPx by remember { mutableIntStateOf(0) }
    val restingPx = restingCoverSize?.let { with(LocalDensity.current) { it.toPx() } }
    val targetScale = if (isPlaying || restingPx == null) 1f else pausedCoverScale(restingPx, coverWidthPx)
    val scale = remember { Animatable(targetScale) }
    var settled by remember { mutableStateOf(false) }
    val scaleSpec = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    LaunchedEffect(targetScale, coverWidthPx > 0) {
        if (coverWidthPx <= 0) return@LaunchedEffect
        // the first size shows at once, so opening the player paused doesn't play the shrink
        if (settled) {
            scale.animateTo(targetScale, scaleSpec)
        } else {
            scale.snapTo(targetScale)
            settled = true
        }
    }
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BookCover(
            coverUrl = coverUrl,
            title = title,
            author = author,
            modifier =
                Modifier
                    .weight(1f, fill = false)
                    .aspectRatio(1f)
                    .onSizeChanged { coverWidthPx = it.width }
                    .graphicsLayer {
                        scaleX = scale.value
                        scaleY = scale.value
                    }.clip(AbstrakShapes.cover),
        )
        if (showProgress) {
            Spacer(modifier = Modifier.height(12.dp))
            BookProgressBar(
                progress = progress,
                modifier =
                    Modifier
                        .layout { measurable, constraints ->
                            // as wide as the cover shows
                            val width = (coverWidthPx * scale.value).roundToInt()
                            val placeable = measurable.measure(Constraints.fixedWidth(width))
                            layout(constraints.constrainWidth(width), placeable.height) { placeable.place(0, 0) }
                        }.graphicsLayer {
                            // and under its bottom edge as it shrinks about its middle
                            translationY = -coverWidthPx * (1f - scale.value) / 2f
                        },
            )
        }
        Spacer(modifier = Modifier.height(titleSpacing))
        BookTitleBlock(
            title = title,
            author = author,
            textAlign = TextAlign.Center,
            onClick = onTitleClick,
        )
    }
}
