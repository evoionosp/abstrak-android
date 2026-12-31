package org.evoionosp.abstrak.presentation.player
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.player.overlay.MINI_CORNER_RADIUS
import org.evoionosp.abstrak.presentation.player.transport.PlayPauseButton
import org.evoionosp.abstrak.presentation.player.transport.SeekButton
import org.evoionosp.abstrak.presentation.player.transport.SeekButtonSize
import org.evoionosp.abstrak.presentation.player.transport.SeekDirection
import org.evoionosp.abstrak.presentation.player.transport.rememberHapticTick
import org.evoionosp.abstrak.presentation.ui.book.BookCover
import org.evoionosp.abstrak.presentation.ui.names.shownNames
import org.evoionosp.abstrak.presentation.ui.nowplaying.MINI_PLAYER_COVER_SIZE

@Composable
internal fun MiniPlayer(
    audiobook: Audiobook,
    chapterTitle: String?,
    isPlaying: Boolean,
    isLoading: Boolean,
    skipBackwardSeconds: Int,
    skipForwardSeconds: Int,
    onAction: (PlayerAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tick = rememberHapticTick()
    Row(
        modifier =
            modifier
                .height(rememberMiniPlayerHeight())
                .padding(MiniPlayerDefaults.Padding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BookCover(
            coverUrl = audiobook.coverUrl,
            title = audiobook.title,
            author = audiobook.author,
            modifier =
                Modifier
                    .size(MINI_PLAYER_COVER_SIZE)
                    .clip(RoundedCornerShape(MINI_CORNER_RADIUS)),
        )
        Spacer(modifier = Modifier.width(4.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center,
        ) {
            val names = shownNames()
            val title = names.title(audiobook.title)
            // the two lines rest and scroll together, so neither starts while the other still moves
            val marquee = rememberMarqueeGroup()
            MarqueeText(
                text = chapterTitle ?: title,
                style = MiniPlayerDefaults.titleStyle().copy(color = MaterialTheme.colorScheme.onSurface),
                group = marquee,
            )
            MarqueeText(
                text = stringResource(R.string.now_playing_mini_subtitle, title, names.author(audiobook.author)),
                style = MiniPlayerDefaults.subtitleStyle().copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
                group = marquee,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        SeekButton(
            direction = SeekDirection.BACKWARD,
            seconds = skipBackwardSeconds,
            onClick = { tick { onAction(PlayerAction.SeekBackward) } },
            size = SeekButtonSize.MINI,
        )
        Spacer(modifier = Modifier.width(8.dp))
        PlayPauseButton(
            isPlaying = isPlaying,
            isLoading = isLoading,
            onClick = { tick { onAction(PlayerAction.TogglePlayPause) } },
        )
        Spacer(modifier = Modifier.width(8.dp))
        SeekButton(
            direction = SeekDirection.FORWARD,
            seconds = skipForwardSeconds,
            onClick = { tick { onAction(PlayerAction.SeekForward) } },
            size = SeekButtonSize.MINI,
        )
    }
}

/**
 * The mini player's height: [MiniPlayerDefaults.MinHeight], or taller where the text size needs it for its two lines,
 * worked out from their styles, so the app shell has it on its first frame and both lines show in full.
 */
@Composable
internal fun rememberMiniPlayerHeight(): Dp {
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val title = MiniPlayerDefaults.titleStyle()
    val subtitle = MiniPlayerDefaults.subtitleStyle()
    val density = LocalDensity.current
    return remember(measurer, title, subtitle, density) {
        val lines =
            measurer.measure(LINE_SAMPLE, title).size.height + measurer.measure(LINE_SAMPLE, subtitle).size.height
        maxOf(MiniPlayerDefaults.MinHeight, with(density) { lines.toDp() } + MiniPlayerDefaults.Padding * 2)
    }
}

/** A line's height is its style's, whatever it reads. */
private const val LINE_SAMPLE = "Hg"

internal object MiniPlayerDefaults {
    val MinHeight = 64.dp
    val Padding = 4.dp

    @Composable
    fun titleStyle(): TextStyle = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)

    @Composable
    fun subtitleStyle(): TextStyle = MaterialTheme.typography.bodySmall
}
