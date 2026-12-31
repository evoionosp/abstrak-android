package org.evoionosp.abstrak.playback.connection

import androidx.media3.common.C
import androidx.media3.common.Player
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.playback.PlaybackPositionCalculator
import org.evoionosp.abstrak.domain.time.WallClock
import org.evoionosp.abstrak.playback.ChapterNavigator
import org.evoionosp.abstrak.playback.NavigableBook
import org.evoionosp.abstrak.playback.PlaybackState
import org.evoionosp.abstrak.playback.PlaybackStatus

/**
 * The session's player and the book in it, which the classes here share: where the book is, and the app's own plays,
 * pauses and seeks, told apart from the ones made outside it. Main thread only.
 */
internal class BookPlayer(
    val scope: CoroutineScope,
    val clock: WallClock,
    val calculator: PlaybackPositionCalculator,
    private val chapterNavigator: ChapterNavigator,
    private val listening: ListeningTracker,
) {
    /** What the app sees of the player. */
    val state = MutableStateFlow(PlaybackState())
    var controller: Player? = null
    var book: LoadedBook? = null
        private set

    /** Where the server has [book]. */
    var serverPlace: ServerPlace? = null
        private set

    /** The book in the player, or else the one shown or on its way. */
    val bookId: String? get() = book?.id ?: state.value.audiobook?.id

    /** True while the app plays the player itself, so its listener leaves that play to it. */
    var isPlayingItself = false
        private set

    /** True while the app pauses the player itself, and saves for that pause on its own. */
    var isPausingItself = false
        private set

    /** True while the app seeks the player itself, and saves for that seek on its own, or not at all. */
    var isSeekingItself = false
        private set

    /** Own seeks (track, position) until the session reports them again: a controller reports each seek twice. */
    private val ownSeeks = ArrayDeque<Pair<Int, Long>>()

    /**
     * When the shown place is from, on the clock that stamps each save's lastUpdate: the record it started from, this
     * device's last listening, seek or save, or the server's place it moved to. A record from elsewhere is compared
     * with it the way ProgressMerge compares records.
     */
    var placeUpdatedAtMs: Long
        get() = state.value.placeUpdatedAtMillis
        set(value) = state.update { it.copy(placeUpdatedAtMillis = value) }

    /** Never moves backwards, so a record already applied or saved can't apply again. */
    fun markPlaceUpdated(atMs: Long = clock.nowMillis()) {
        placeUpdatedAtMs = maxOf(placeUpdatedAtMs, atMs)
    }

    /** Makes [book] the loaded one, starting at [startSeconds], a place from [placeDatedAtMs]. */
    fun take(
        book: LoadedBook,
        serverPlace: ServerPlace,
        startSeconds: Double,
        placeDatedAtMs: Long,
    ) {
        release()
        this.book = book
        this.serverPlace = serverPlace
        chapterNavigator.use(NavigableBook(book.id, book.chapters, book.tracks, book.totalSeconds))
        listening.start(book, startSeconds)
        placeUpdatedAtMs = placeDatedAtMs
    }

    /** Stops the player and empties it. */
    fun clear() {
        release()
        controller?.stop()
        controller?.clearMediaItems()
        chapterNavigator.clear()
        state.value = PlaybackState()
    }

    private fun release() {
        listening.end()
        book?.release()
        book = null
        serverPlace = null
        ownSeeks.clear()
    }

    /** Nothing is on its way any more: [state] shows the book in the player, if any, and follows the player again. */
    fun showLoaded() {
        state.update { it.copy(audiobook = book?.audiobook, status = PlaybackStatus.PAUSED) }
        refresh()
    }

    /** Brings [state] up to date with the player, unless it shows a book that isn't in it yet. */
    fun refresh() {
        val player = controller ?: return
        if (state.value.isPreparing || state.value.isRestored) return
        state.update {
            it.copy(
                status = statusOf(player),
                durationMs = player.duration,
                currentPositionMs = player.currentPosition,
                playbackSpeed = player.playbackParameters.speed,
            )
        }
    }

    private fun statusOf(player: Player): PlaybackStatus {
        val isWaiting =
            serverPlace?.isPlayWaiting == true ||
                (player.playbackState == Player.STATE_BUFFERING && player.playWhenReady)
        return when {
            player.isPlaying -> PlaybackStatus.PLAYING
            isWaiting -> PlaybackStatus.BUFFERING
            else -> PlaybackStatus.PAUSED
        }
    }

    /** Where the player is in the whole book this moment. */
    fun bookSeconds(): Double {
        val player = controller ?: return 0.0
        val index = player.currentMediaItemIndex
        if (index == C.INDEX_UNSET) return 0.0
        return calculator.absolutePosition(index, player.currentPosition, book?.tracks.orEmpty())
    }

    /** Where [position] is in the whole book. */
    fun bookSeconds(position: Player.PositionInfo): Double =
        calculator.absolutePosition(position.mediaItemIndex, position.positionMs, book?.tracks.orEmpty())

    /** Where the loaded book is, or was at [seconds], dated when that place is from. */
    fun place(seconds: Double = bookSeconds()): PlaybackProgress =
        PlaybackProgress(
            currentTimeSeconds = seconds,
            durationSeconds = book?.totalSeconds?.takeIf { it > 0 },
            isFinished = false,
            lastUpdateMillis = placeUpdatedAtMs,
        )

    fun play() {
        isPlayingItself = true
        try {
            controller?.play()
        } finally {
            isPlayingItself = false
        }
    }

    /** Pauses for a caller that saves the place itself, so the player's own pause event doesn't save it again. */
    fun pause() {
        book?.pausedAtMs = clock.nowMillis()
        isPausingItself = true
        try {
            controller?.pause()
        } finally {
            isPausingItself = false
        }
    }

    /** Runs [seek] to [landsAt] (track, position) so neither of the player's two reports of it saves it again. */
    fun seek(
        landsAt: Pair<Int, Long>,
        seek: (Player) -> Unit,
    ) {
        val player = controller ?: return
        ownSeeks.addLast(landsAt)
        while (ownSeeks.size > MAX_OWN_SEEKS_AWAITED) ownSeeks.removeFirst()
        isSeekingItself = true
        try {
            seek(player)
        } finally {
            isSeekingItself = false
        }
    }

    /**
     * Whether [position] is the session confirming one of the app's own seeks, which it then forgets: a chapter jump
     * or a skip going there has landed.
     */
    fun confirmsOwnSeek(position: Player.PositionInfo): Boolean {
        val landing =
            ownSeeks.firstOrNull { (index, positionMs) ->
                index == position.mediaItemIndex && abs(positionMs - position.positionMs) <= SAME_LANDING_MS
            } ?: return false
        ownSeeks.remove(landing)
        chapterNavigator.landed(bookSeconds(position))
        return true
    }

    /** Moves the loaded book to [seconds] on the app's own account: nothing is saved, and it isn't listening. */
    fun moveTo(seconds: Double) {
        val target = calculator.resolveSeekPosition(seconds, book?.tracks.orEmpty())
        seek(target.trackIndex to target.offsetMs) { it.seekTo(target.trackIndex, target.offsetMs) }
        listening.restartAt(seconds)
        state.update { it.copy(currentBookPositionSeconds = seconds) }
    }

    private companion object {
        const val MAX_OWN_SEEKS_AWAITED = 4

        /** How close the session's report of a seek is to where it landed here, for the same seek. */
        const val SAME_LANDING_MS = 1_000L
    }
}
