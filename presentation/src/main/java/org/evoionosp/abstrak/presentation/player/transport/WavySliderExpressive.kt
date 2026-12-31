package org.evoionosp.abstrak.presentation.player.transport
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.max
import androidx.compose.ui.util.lerp
import kotlin.math.abs
import kotlin.math.roundToInt

private val TrackStrokeWidth = 5.dp

/** The round thumb's size, and the line it turns into while dragged. */
private val ThumbSize = 16.dp
private val DraggedThumbWidth = TrackStrokeWidth * 1.2f
private val DraggedThumbHeight = 24.dp

/** The place is read out in hundredths, not at every frame. */
private const val SPOKEN_STEPS = 100

/** Steps of the value that glide: a longer one is a jump, and a shorter one can't be seen. */
private val GLIDING_STEPS = 0.0001f..0.1f
private const val FIRST_GLIDE_NANOS = 180_000_000L
private const val SHORTEST_GLIDE_NANOS = 1_000_000L
private const val LONGEST_GLIDE_NANOS = 250_000_000L

/**
 * A slider from 0 to 1 whose played part waves while [isPlaying] and lies flat while dragged. [onValueChange] hears
 * each place dragged to, and [onValueCommit] the one it was let go at.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun WavySliderExpressive(
    value: () -> Float,
    onValueChange: (Float) -> Unit,
    onValueCommit: (Float) -> Unit,
    isPlaying: Boolean,
    semanticsLabel: String,
    modifier: Modifier = Modifier,
    activeColor: Color = MaterialTheme.colorScheme.primary,
    inactiveTrackColor: Color = MaterialTheme.colorScheme.surfaceVariant,
) {
    val currentValue by rememberUpdatedState(value)
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val currentOnValueCommit by rememberUpdatedState(onValueCommit)
    val progress = remember { derivedStateOf { currentValue().coerceIn(0f, 1f) } }
    val spokenProgress by remember {
        derivedStateOf {
            (progress.value * SPOKEN_STEPS).roundToInt() /
                SPOKEN_STEPS.toFloat()
        }
    }
    var isDragged by remember { mutableStateOf(false) }
    val dragFraction by animateFloatAsState(
        targetValue = if (isDragged) 1f else 0f,
        animationSpec = tween(250, easing = FastOutSlowInEasing),
        label = "thumb",
    )
    val amplitude by animateFloatAsState(
        targetValue = if (isPlaying && !isDragged) 1f else 0f,
        animationSpec = ProgressIndicatorDefaults.ProgressAnimationSpec,
        label = "amplitude",
    )
    val shownProgress = rememberGliding(progress, isDragged)
    val strokeWidthPx = with(LocalDensity.current) { TrackStrokeWidth.toPx() }
    val stroke = remember(strokeWidthPx) { Stroke(width = strokeWidthPx, cap = StrokeCap.Round) }
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .height(max(WavyProgressIndicatorDefaults.LinearContainerHeight, DraggedThumbHeight))
                .clearAndSetSemantics {
                    contentDescription = semanticsLabel
                    progressBarRangeInfo = ProgressBarRangeInfo(current = spokenProgress, range = 0f..1f)
                    setProgress { requested ->
                        val place = requested.coerceIn(0f, 1f)
                        currentOnValueChange(place)
                        currentOnValueCommit(place)
                        true
                    }
                },
        contentAlignment = Alignment.Center,
    ) {
        // clear of the thumb on both sides, and a little more of a wave's slope
        val halfThumb = lerp(ThumbSize, DraggedThumbWidth, dragFraction) / 2
        val gap = lerp(6.dp, halfThumb + 1.2.dp, dragFraction)
        LinearWavyProgressIndicator(
            progress = { shownProgress.floatValue },
            modifier = Modifier.fillMaxWidth().clearAndSetSemantics { },
            color = activeColor,
            trackColor = inactiveTrackColor,
            stroke = stroke,
            trackStroke = stroke,
            gapSize = gap * 2f * (1f + 0.1573f * amplitude * amplitude),
            stopSize = 3.dp,
            amplitude = { shown -> if (shown > 0f) amplitude else 0f },
            wavelength = WavyProgressIndicatorDefaults.LinearDeterminateWavelength,
            waveSpeed = WavyProgressIndicatorDefaults.LinearDeterminateWavelength / 2f,
        )
        Canvas(modifier = Modifier.fillMaxSize()) {
            val width = lerp(ThumbSize.toPx(), DraggedThumbWidth.toPx(), dragFraction)
            val height = lerp(ThumbSize.toPx(), DraggedThumbHeight.toPx(), dragFraction)
            val left =
                (size.width * shownProgress.floatValue - width / 2).coerceIn(
                    0f,
                    (size.width - width).coerceAtLeast(0f),
                )
            drawRoundRect(
                color = activeColor,
                topLeft = Offset(left, (size.height - height) / 2),
                size = Size(width, height),
                cornerRadius = CornerRadius(width / 2),
            )
        }
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        fun placeAt(x: Float): Float = (x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            isDragged = true
                            var place = placeAt(down.position.x)
                            try {
                                currentOnValueChange(place)
                                while (true) {
                                    val finger = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                    if (finger.pressed && finger.position == finger.previousPosition) continue
                                    finger.consume()
                                    if (!finger.pressed) break
                                    place = placeAt(finger.position.x)
                                    currentOnValueChange(place)
                                }
                            } finally {
                                // a drag cut short, as when the player closes, ends where it was
                                isDragged = false
                                currentOnValueCommit(place)
                            }
                        }
                    },
        )
    }
}

/** [progress], each small step of it spread over about the time since the last one, so the thumb glides as it plays. */
@Composable
private fun rememberGliding(
    progress: State<Float>,
    isDragged: Boolean,
): FloatState {
    val shown = remember { mutableFloatStateOf(progress.value) }
    var steppedAtNanos by remember { mutableLongStateOf(0L) }
    LaunchedEffect(isDragged) {
        snapshotFlow { progress.value }.collect { target ->
            val from = shown.floatValue
            val nowNanos = System.nanoTime()
            val glideNanos =
                if (steppedAtNanos == 0L) {
                    FIRST_GLIDE_NANOS
                } else {
                    (nowNanos - steppedAtNanos).coerceIn(SHORTEST_GLIDE_NANOS, LONGEST_GLIDE_NANOS)
                } * 9 / 10
            steppedAtNanos = nowNanos
            if (isDragged || abs(target - from) !in GLIDING_STEPS) {
                shown.floatValue = target
                return@collect
            }
            val startedAtNanos = withFrameNanos { it }
            do {
                val fraction = ((withFrameNanos { it } - startedAtNanos).toFloat() / glideNanos).coerceIn(0f, 1f)
                shown.floatValue = lerp(from, progress.value, fraction)
            } while (fraction < 1f)
        }
    }
    return shown
}
