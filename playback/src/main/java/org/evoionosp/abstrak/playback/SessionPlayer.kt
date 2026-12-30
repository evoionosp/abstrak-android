package org.evoionosp.abstrak.playback
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import org.evoionosp.abstrak.domain.settings.AppSettings

/** How the media session's skip buttons move: by the app's skip lengths, or a chapter at a time. */
internal data class SessionSkip(
    val backwardSeconds: Int = AppSettings.DEFAULT_SKIP_BACKWARD_SECONDS,
    val forwardSeconds: Int = AppSettings.DEFAULT_SKIP_FORWARD_SECONDS,
    val skipsChapters: Boolean = false,
) {
    val backwardMs: Long get() = backwardSeconds * MILLIS_PER_SECOND
    val forwardMs: Long get() = forwardSeconds * MILLIS_PER_SECOND

    private companion object {
        const val MILLIS_PER_SECOND = 1_000L
    }
}

/**
 * The player the media session serves to the notification, the lock screen, headsets, cars and the app itself.
 * Its skip back and forward jump the app's skip lengths, across audio files, and presses in quick succession add up.
 * Its previous and next go to the previous or next chapter when [skip] goes by chapters, through the same
 * [ChapterNavigator] as the app's chapter buttons, and jump the skip lengths otherwise. Nothing outside the app moves a
 * whole audio file.
 */
@OptIn(UnstableApi::class)
internal class SessionPlayer(
    player: Player,
    private val navigator: ChapterNavigator,
    private val onStop: () -> Unit = {},
) : ForwardingSimpleBasePlayer(player) {
    var skip = SessionSkip()
        set(value) {
            if (field == value) return
            field = value
            invalidateState()
        }

    override fun getState(): State {
        val state = super.getState()
        val commands = state.availableCommands
        val available =
            commands
                .buildUpon()
                .removeAll(
                    Player.COMMAND_SEEK_TO_PREVIOUS,
                    Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                    Player.COMMAND_SEEK_TO_NEXT,
                    Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                ).addIf(Player.COMMAND_SEEK_TO_PREVIOUS, commands.contains(Player.COMMAND_SEEK_BACK))
                .addIf(Player.COMMAND_SEEK_TO_NEXT, commands.contains(Player.COMMAND_SEEK_FORWARD))
                .build()
        return state
            .buildUpon()
            .setAvailableCommands(available)
            .setSeekBackIncrementMs(skip.backwardMs)
            .setSeekForwardIncrementMs(skip.forwardMs)
            .build()
    }

    override fun handleStop(): ListenableFuture<*> {
        onStop()
        return super.handleStop()
    }

    override fun handleSeek(
        mediaItemIndex: Int,
        positionMs: Long,
        seekCommand: Int,
    ): ListenableFuture<*> {
        when (seekCommand) {
            Player.COMMAND_SEEK_BACK -> skipBy(-skip.backwardSeconds)
            Player.COMMAND_SEEK_FORWARD -> skipBy(skip.forwardSeconds)
            Player.COMMAND_SEEK_TO_PREVIOUS -> previous()
            Player.COMMAND_SEEK_TO_NEXT -> next()
            else -> return super.handleSeek(mediaItemIndex, positionMs, seekCommand)
        }
        return Futures.immediateVoidFuture()
    }

    private fun previous() {
        if (goesByChapter()) jump(navigator::previousChapter) else skipBy(-skip.backwardSeconds)
    }

    private fun next() {
        if (goesByChapter()) jump(navigator::nextChapter) else skipBy(skip.forwardSeconds)
    }

    private fun goesByChapter(): Boolean = skip.skipsChapters && navigator.hasChapters.value

    private fun jump(target: (fromSeconds: Double) -> Double?) {
        val from = bookSeconds() ?: return
        target(from)?.let(::seekToBookSeconds)
    }

    private fun skipBy(seconds: Int) {
        val from = bookSeconds()
        if (from == null) {
            skipInTrack(seconds * MILLIS_PER_SECOND)
            return
        }
        seekToBookSeconds(navigator.skip(from, seconds.toDouble()))
    }

    private fun seekToBookSeconds(seconds: Double) {
        val at = navigator.trackPosition(seconds) ?: return
        player.seekTo(at.trackIndex, at.offsetMs)
        navigator.landed(seconds)
    }

    private fun bookSeconds(): Double? {
        val index = player.currentMediaItemIndex
        if (index == C.INDEX_UNSET) return null
        return navigator.bookSeconds(index, player.currentPosition)
    }

    /** Without the book's audio files to go by, a skip stays in the file playing. */
    private fun skipInTrack(offsetMs: Long) {
        val durationMs = player.duration
        val targetMs = player.currentPosition + offsetMs
        player.seekTo((if (durationMs == C.TIME_UNSET) targetMs else minOf(targetMs, durationMs)).coerceAtLeast(0L))
    }

    private companion object {
        const val MILLIS_PER_SECOND = 1_000L
    }
}
