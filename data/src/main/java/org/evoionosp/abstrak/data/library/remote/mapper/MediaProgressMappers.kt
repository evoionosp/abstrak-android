package org.evoionosp.abstrak.data.library.remote.mapper
import org.evoionosp.abstrak.data.audiobook.local.entity.BookProgressEntity
import org.evoionosp.abstrak.data.audiobook.local.mapper.toEntity
import org.evoionosp.abstrak.data.library.remote.dto.MediaProgressDto
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress

internal fun MediaProgressDto.toPlaybackProgress(): PlaybackProgress =
    PlaybackProgress(
        currentTimeSeconds = currentTime ?: 0.0,
        durationSeconds = duration,
        isFinished = isFinished ?: false,
        lastUpdateMillis = lastUpdate ?: 0L,
        finishedAtMillis = finishedAt?.takeIf { isFinished == true && it > 0L },
    )

/** A book's record as the device keeps it; null for a podcast episode's, or one that names no book. */
internal fun MediaProgressDto.toBookProgressEntity(): BookProgressEntity? {
    val audiobookId = libraryItemId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (!episodeId.isNullOrBlank()) return null
    if (mediaItemType != null && !mediaItemType.equals("book", ignoreCase = true)) return null
    return toPlaybackProgress()
        .toEntity(audiobookId, progress)
        .copy(hiddenFromContinueListening = hideFromContinueListening == true)
}
