package org.evoionosp.abstrak.domain.testing

import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.repository.AudiobookRepository
import org.evoionosp.abstrak.domain.library.model.DomainResult

/**
 * One book's progress as an Audiobookshelf server keeps it (`MediaProgress.applyProgressUpdate`).
 * [over] puts it behind a [FakeAudiobookRepository], which still records every request.
 */
class AudiobookshelfProgressServer(
    var currentTimeSeconds: Double = 0.0,
    var isFinished: Boolean = false,
    var lastUpdateMillis: Long = 0L,
    var durationSeconds: Double? = null,
    var hasRecord: Boolean = true,
    private val nowMillis: () -> Long = { 0L },
) {
    /** The places it took, in order: what a listener on another device would have seen. */
    val history = mutableListOf<Double>()

    val record: PlaybackProgress?
        get() =
            PlaybackProgress(
                currentTimeSeconds = currentTimeSeconds,
                durationSeconds = durationSeconds,
                isFinished = isFinished,
                lastUpdateMillis = lastUpdateMillis,
            ).takeIf { hasRecord }

    fun apply(progress: PlaybackProgress) {
        if (isFinished && !progress.isFinished) {
            // un-finished: back to the start, whatever place came with it
            isFinished = false
            currentTimeSeconds = 0.0
        } else {
            isFinished = progress.isFinished
            currentTimeSeconds = progress.currentTimeSeconds
        }
        durationSeconds = progress.durationSeconds ?: durationSeconds
        lastUpdateMillis = progress.lastUpdateMillis.takeIf { it > 0L } ?: nowMillis()
        hasRecord = true
        history += currentTimeSeconds
    }

    fun over(recording: FakeAudiobookRepository): AudiobookRepository =
        object : AudiobookRepository by recording {
            override suspend fun fetchProgress(
                baseUrl: String,
                accessToken: String,
                audiobookId: String,
            ): DomainResult<PlaybackProgress?> {
                recording.fetchProgress(baseUrl, accessToken, audiobookId)
                return DomainResult.Success(record)
            }

            override suspend fun saveProgress(
                baseUrl: String,
                accessToken: String,
                audiobookId: String,
                progress: PlaybackProgress,
            ): DomainResult<Unit> {
                val answer = recording.saveProgress(baseUrl, accessToken, audiobookId, progress)
                if (answer is DomainResult.Success) apply(progress)
                return answer
            }
        }
}
