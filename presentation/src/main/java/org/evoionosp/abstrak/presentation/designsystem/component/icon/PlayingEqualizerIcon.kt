package org.evoionosp.abstrak.presentation.designsystem.component.icon
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private const val BARS = 4

/** How high the bars stand, of the icon's height, while nothing plays. */
private const val RESTING_HEIGHT = 0.45f

@Composable
fun PlayingEqualizerIcon(
    isAnimating: Boolean,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    // only while it moves: an infinite transition asks for every frame, whether or not anything reads it
    val heights = if (isAnimating) movingBarHeights() else null
    Row(
        modifier = modifier.height(20.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        repeat(BARS) { index ->
            Box(
                modifier =
                    Modifier
                        .width(3.dp)
                        .fillMaxHeight()
                        .drawBehind {
                            val height = size.height * (heights?.get(index)?.value ?: RESTING_HEIGHT)
                            drawRoundRect(
                                color = color,
                                topLeft = Offset(0f, size.height - height),
                                size = Size(size.width, height),
                                cornerRadius = CornerRadius(2.dp.toPx()),
                            )
                        },
            )
        }
    }
}

@Composable
private fun movingBarHeights(): List<State<Float>> {
    val transition = rememberInfiniteTransition(label = "equalizer")
    return List(BARS) { index ->
        transition.animateFloat(
            initialValue = 0.3f,
            targetValue = 1f,
            animationSpec =
                infiniteRepeatable(
                    animation = tween(durationMillis = 360 + index * 90, easing = LinearEasing),
                    repeatMode = RepeatMode.Reverse,
                ),
            label = "bar$index",
        )
    }
}
