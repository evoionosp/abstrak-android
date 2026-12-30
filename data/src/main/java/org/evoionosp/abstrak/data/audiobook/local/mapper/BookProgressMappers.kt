package org.evoionosp.abstrak.data.audiobook.local.mapper
import org.evoionosp.abstrak.data.audiobook.local.entity.BookProgressEntity
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress

internal fun BookProgressEntity.toDomain(): PlaybackProgress =
    PlaybackProgress(
        currentTimeSeconds = currentTimeSeconds,
        durationSeconds = durationSeconds,
        isFinished = isFinished,
        lastUpdateMillis = lastUpdateMillis,
        finishedAtMillis = finishedAtMillis.takeIf { isFinished },
    )

/** [progress] as the server keeps it; derived from the place when it's null. */
internal fun PlaybackProgress.toEntity(
    audiobookId: String,
    progress: Double? = null,
): BookProgressEntity =
    BookProgressEntity(
        audiobookId = audiobookId,
        currentTimeSeconds = currentTimeSeconds.coerceAtLeast(0.0),
        durationSeconds = durationSeconds?.takeIf { it > 0.0 },
        progress = progress?.coerceIn(0.0, 1.0) ?: fractionDone(),
        isFinished = isFinished,
        finishedAtMillis = finishedAtMillis.takeIf { isFinished },
        lastUpdateMillis = lastUpdateMillis,
    )

/** 1 once finished, else the place over the length; 0 when the length isn't known. */
internal fun PlaybackProgress.fractionDone(): Double {
    if (isFinished) return 1.0
    val duration = durationSeconds?.takeIf { it > 0.0 } ?: return 0.0
    return (currentTimeSeconds / duration).coerceIn(0.0, 1.0)
}
