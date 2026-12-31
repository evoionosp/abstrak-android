package org.evoionosp.abstrak.playback.connection

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.audiobook.playback.PlaybackPositionCalculator
import org.evoionosp.abstrak.domain.download.usecase.DeleteFinishedChapterDownloadsUseCase
import org.evoionosp.abstrak.domain.settings.AppSettingsStore
import org.evoionosp.abstrak.domain.stats.model.Heard
import org.evoionosp.abstrak.domain.stats.usecase.RecordListeningUseCase
import org.evoionosp.abstrak.domain.time.WallClock
import org.evoionosp.abstrak.playback.ListeningMeter
import timber.log.Timber

/**
 * What is heard of the loaded book, by where the player is each second: the time listened, for the stats, and the
 * chapters listened to their end, whose downloads go if the listener has them deleted then. A jump is neither.
 */
internal class ListeningTracker(
    private val scope: CoroutineScope,
    private val clock: WallClock,
    private val calculator: PlaybackPositionCalculator,
    private val recordListening: RecordListeningUseCase,
    private val deleteFinishedChapterDownloads: DeleteFinishedChapterDownloadsUseCase,
    private val appSettingsStore: AppSettingsStore,
) {
    private var book: LoadedBook? = null
    private var meter: ListeningMeter? = null
    private val finishedChapters = mutableSetOf<Int>()
    private var deletesFinishedDownloads = false

    /** Where the player was when last looked at. */
    private var lastSeconds = 0.0
    private var lastAtMs = 0L

    /** Whether the last look found listening: only then does playing off the end finish the last chapter. */
    private var wasListening = false

    fun followSettings() {
        scope.launch {
            appSettingsStore.settings
                .map { it.autoDeleteFinishedDownloads }
                .distinctUntilChanged()
                .collect { deletesFinishedDownloads = it }
        }
    }

    fun start(
        book: LoadedBook,
        atSeconds: Double,
    ) {
        this.book = book
        meter = ListeningMeter(book.accountKey, book.audiobook.libraryId, book.id)
        finishedChapters.clear()
        restartAt(atSeconds)
    }

    /** A seek isn't listening: the next look measures from where it landed, so it can't finish a chapter. */
    fun restartAt(seconds: Double) {
        lastSeconds = seconds
        lastAtMs = clock.nowMillis()
        wasListening = false
    }

    /** The player is at [seconds] now, at [speed]: the player's own, as a car or a watch can change it too. */
    fun onTick(
        seconds: Double,
        nowMs: Long,
        speed: Float,
        isPlaying: Boolean,
    ) {
        val book = book ?: return
        val elapsedMs = nowMs - lastAtMs
        onFinished(book, calculator.chaptersPlayedThrough(lastSeconds, seconds, elapsedMs, speed, book.chapters))
        // standing still says nothing new; moving on says whether it was listening or a jump
        if (seconds != lastSeconds) {
            wasListening =
                seconds > lastSeconds && calculator.couldBeListening(lastSeconds, seconds, elapsedMs, speed)
            if (wasListening) meter?.heard(lastSeconds, seconds, speed, nowMs)
        }
        meter?.due(isPlaying)?.let(::recordInBackground)
        lastSeconds = seconds
        lastAtMs = nowMs
    }

    /** Playing off the end of the book, at [endSeconds], finishes the chapters listened to it, the last one included. */
    fun onPlayedToEnd(
        endSeconds: Double,
        speed: Float,
    ) {
        val book = book?.takeIf { wasListening } ?: return
        val elapsedMs = clock.nowMillis() - lastAtMs
        onFinished(book, calculator.chaptersPlayedToEnd(lastSeconds, endSeconds, elapsedMs, speed, book.chapters))
    }

    /** The book is on its way out of the player: what was heard of it and not recorded yet is recorded. */
    fun end() {
        meter?.end()?.let(::recordInBackground)
        meter = null
        book = null
    }

    /** As [end], returning once it's recorded. */
    suspend fun endNow() {
        meter?.end()?.let { record(it) }
        meter = null
        book = null
    }

    private fun recordInBackground(heard: Heard) {
        scope.launch { record(heard) }
    }

    private suspend fun record(heard: Heard) {
        try {
            recordListening(heard)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Recording the time listened to %s failed", heard.audiobookId)
        }
    }

    private fun onFinished(
        book: LoadedBook,
        chapters: IntRange,
    ) {
        if (!finishedChapters.addAll(chapters) || !deletesFinishedDownloads) return
        val finished = finishedChapters.toSet()
        scope.launch {
            try {
                deleteFinishedChapterDownloads(book.audiobook.libraryId, book.id, finished)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Deleting finished chapters of %s failed", book.id)
            }
        }
    }
}
