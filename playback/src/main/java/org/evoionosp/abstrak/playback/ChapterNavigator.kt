package org.evoionosp.abstrak.playback
import android.os.SystemClock
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookTrack
import org.evoionosp.abstrak.domain.audiobook.playback.ChapterJump
import org.evoionosp.abstrak.domain.audiobook.playback.ChapterSkipPolicy
import org.evoionosp.abstrak.domain.audiobook.playback.PlaybackPositionCalculator
import org.evoionosp.abstrak.domain.audiobook.playback.TrackPosition

/** The book chapter skips and seek skips move in: its chapters, its audio files and its length. */
internal data class NavigableBook(
    val audiobookId: String,
    val chapters: List<AudiobookChapter>,
    val tracks: List<AudiobookTrack>,
    val totalSeconds: Double,
)

/**
 * The one place chapter skips and seek skips are worked out, whoever asks: [PlaybackConnection] for the app, and
 * [SessionPlayer] for the notification, headsets and cars. Chapter skips follow [ChapterSkipPolicy], so presses in quick
 * succession move one chapter. Seek skips go in book seconds, across audio files, and add up: each starts from where
 * the last one is going until it lands. The caller seeks, and says when a seek [landed]. Main thread only.
 */
@Singleton
class ChapterNavigator internal constructor(
    private val calculator: PlaybackPositionCalculator,
    private val uptimeMs: () -> Long,
) {
    @Inject
    constructor(calculator: PlaybackPositionCalculator) : this(calculator, SystemClock::uptimeMillis)

    private var book: NavigableBook? = null
    private var lastJump: ChapterJump? = null

    /** Where the last chapter jump or seek skip is going, and since when, until it lands. */
    private var pending: Pair<Double, Long>? = null

    /** Where the last seek skip went, and when it was asked for: a seek landing there is that skip's. */
    private var lastSkip: Pair<Double, Long>? = null
    private val _hasChapters = MutableStateFlow(false)

    /** Whether the book has chapters to go by. */
    val hasChapters: StateFlow<Boolean> = _hasChapters.asStateFlow()

    /** The book loaded, or the last book shown with nothing loaded; another book starts over. */
    internal fun use(book: NavigableBook) {
        if (book == this.book) return
        if (book.audiobookId != this.book?.audiobookId) {
            lastJump = null
            pending = null
            lastSkip = null
        }
        this.book = book
        _hasChapters.value = book.chapters.isNotEmpty()
    }

    internal fun clear() {
        book = null
        lastJump = null
        pending = null
        lastSkip = null
        _hasChapters.value = false
    }

    /** Where [positionMs] into the audio file at [trackIndex] is in the book; null without the book's files. */
    internal fun bookSeconds(
        trackIndex: Int,
        positionMs: Long,
    ): Double? {
        val tracks = book?.tracks?.takeIf { it.isNotEmpty() } ?: return null
        return calculator.absolutePosition(trackIndex, positionMs, tracks)
    }

    /** The audio file and the place in it for [seconds] into the book; null without the book's files. */
    internal fun trackPosition(seconds: Double): TrackPosition? {
        val tracks = book?.tracks?.takeIf { it.isNotEmpty() } ?: return null
        return calculator.resolveSeekPosition(seconds, tracks)
    }

    /** Where Next goes from [fromSeconds]; null when it goes nowhere: past the last chapter, or a jump not settled. */
    internal fun nextChapter(fromSeconds: Double): Double? =
        jump(fromSeconds) { from, chapters -> ChapterSkipPolicy.nextChapterStart(from, chapters) }

    /** Where Previous goes from [fromSeconds]; null while the last jump hasn't settled. */
    internal fun previousChapter(fromSeconds: Double): Double? =
        jump(fromSeconds) { from, chapters -> ChapterSkipPolicy.previousTarget(from, chapters) }

    /** Where a seek skip of [deltaSeconds] goes: from where the last one is going, else from [fromSeconds]. */
    internal fun skip(
        fromSeconds: Double,
        deltaSeconds: Double,
    ): Double {
        val nowMs = uptimeMs()
        val totalSeconds = book?.totalSeconds?.takeIf { it > 0 } ?: Double.MAX_VALUE
        val to = (start(fromSeconds, nowMs) + deltaSeconds).coerceIn(0.0, totalSeconds)
        pending = to to nowMs
        lastSkip = to to nowMs
        return to
    }

    /** Whether a seek that landed at [seconds] is the seek skip asked for a moment ago, rather than a place picked. */
    internal fun isSkipLanding(seconds: Double): Boolean {
        val (to, askedAtMs) = lastSkip ?: return false
        val lately = uptimeMs() - askedAtMs < ChapterSkipPolicy.UNCONFIRMED_JUMP_MILLIS
        return lately && abs(to - seconds) <= SAME_PLACE_SECONDS
    }

    /** The player is at [seconds] after a seek: a jump or skip going there has landed. */
    internal fun landed(seconds: Double) {
        val nowMs = uptimeMs()
        pending?.let { (to, _) -> if (abs(to - seconds) <= SAME_PLACE_SECONDS) pending = null }
        lastJump?.let { jump ->
            if (jump.landedAtMs == null && abs(jump.toSeconds - seconds) <= SAME_PLACE_SECONDS) {
                lastJump = jump.copy(landedAtMs = nowMs)
            }
        }
    }

    private inline fun jump(
        fromSeconds: Double,
        target: (from: Double, chapters: List<AudiobookChapter>) -> Double?,
    ): Double? {
        val book = book ?: return null
        val nowMs = uptimeMs()
        if (!ChapterSkipPolicy.mayJump(nowMs, lastJump)) return null
        val to = target(start(fromSeconds, nowMs), book.chapters) ?: return null
        lastJump = ChapterJump(to, nowMs)
        pending = to to nowMs
        return to
    }

    /** A skip starts from where the last one is going, unless that never landed. */
    private fun start(
        fromSeconds: Double,
        nowMs: Long,
    ): Double =
        pending
            ?.takeIf { (_, askedAtMs) -> nowMs - askedAtMs < ChapterSkipPolicy.UNCONFIRMED_JUMP_MILLIS }
            ?.first ?: fromSeconds

    private companion object {
        /** How close a seek's landing is to where a jump was going, for the same jump. */
        const val SAME_PLACE_SECONDS = 1.0
    }
}
