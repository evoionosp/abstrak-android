package org.evoionosp.abstrak.presentation.ui.book
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * How far through the whole book the listener is, as Material 3 Expressive's thin linear progress
 * indicator: 4dp tall with round ends, the listened part in the primary color, a gap, the rest of
 * the track, and a stop dot at its end. [stopIndicatorColor] lets a caller fade the dot out with
 * the track.
 */
@Composable
fun BookProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    trackColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    stopIndicatorColor: Color = MaterialTheme.colorScheme.primary,
) {
    LinearProgressIndicator(
        progress = { progress },
        modifier = modifier.height(BookProgressBarDefaults.Height),
        color = MaterialTheme.colorScheme.primary,
        trackColor = trackColor,
        strokeCap = ProgressIndicatorDefaults.LinearStrokeCap,
        gapSize = ProgressIndicatorDefaults.LinearIndicatorTrackGapSize,
        drawStopIndicator = {
            ProgressIndicatorDefaults.drawStopIndicator(
                drawScope = this,
                stopSize = ProgressIndicatorDefaults.LinearTrackStopIndicatorSize,
                color = stopIndicatorColor,
                strokeCap = ProgressIndicatorDefaults.LinearStrokeCap,
            )
        },
    )
}

object BookProgressBarDefaults {
    /** Material's standard, thin, linear progress indicator. */
    val Height = 4.dp
}
