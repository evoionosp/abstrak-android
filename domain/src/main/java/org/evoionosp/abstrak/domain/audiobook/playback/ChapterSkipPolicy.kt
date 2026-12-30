package org.evoionosp.abstrak.domain.audiobook.playback
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter

/** A chapter jump on its way to [toSeconds]: asked for at [askedAtMs], and landed in the player at [landedAtMs]. */
data class ChapterJump(
    val toSeconds: Double,
    val askedAtMs: Long,
    val landedAtMs: Long? = null,
)

/**
 * Where a chapter skip goes, and when one may go, for every controller: the app, the notification, headsets and cars.
 * Previous restarts the chapter, or goes to the one before within its first [RESTART_WITHIN_SECONDS]; in the first
 * chapter it always restarts. Next goes to the next chapter's start, and past the last one nowhere. A skip is ignored
 * while the last jump is on its way and for [SETTLE_MILLIS] after it lands, so presses in quick succession move one
 * chapter. Times are on one monotonic clock.
 */
object ChapterSkipPolicy {
    const val RESTART_WITHIN_SECONDS = 3.0
    const val SETTLE_MILLIS = 500L

    /** A jump the player never confirms stops holding skips back after this long. */
    const val UNCONFIRMED_JUMP_MILLIS = 2_000L

    fun nextChapterStart(
        positionSeconds: Double,
        chapters: List<AudiobookChapter>,
    ): Double? =
        chapters
            .firstOrNull { it.startInSeconds > positionSeconds }
            ?.startInSeconds
            ?.toDouble()

    /** Without chapters, the book is one chapter: Previous goes to its start. */
    fun previousTarget(
        positionSeconds: Double,
        chapters: List<AudiobookChapter>,
    ): Double {
        val current = chapters.indexOfLast { it.startInSeconds <= positionSeconds }
        if (current < 0) return 0.0
        val currentStart = chapters[current].startInSeconds.toDouble()
        return if (current == 0 || positionSeconds - currentStart > RESTART_WITHIN_SECONDS) {
            currentStart
        } else {
            chapters[current - 1].startInSeconds.toDouble()
        }
    }

    /** Whether a chapter skip asked for at [nowMs] goes, after the [last] jump. */
    fun mayJump(
        nowMs: Long,
        last: ChapterJump?,
    ): Boolean {
        if (last == null) return true
        val landedAtMs = last.landedAtMs ?: return nowMs - last.askedAtMs >= UNCONFIRMED_JUMP_MILLIS
        return nowMs - landedAtMs >= SETTLE_MILLIS
    }
}
