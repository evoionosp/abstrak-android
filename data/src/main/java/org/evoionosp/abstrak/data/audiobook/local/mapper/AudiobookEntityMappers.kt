package org.evoionosp.abstrak.data.audiobook.local.mapper
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookChapterEntity
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookDetailEntity
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookEntity
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookTrackEntity
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookDetail
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookTrack

internal fun AudiobookEntity.toDomain(): Audiobook =
    Audiobook(
        id = id,
        libraryId = libraryId,
        title = title.ifEmpty { null },
        author = savedAuthor(author),
        coverUrl = coverUrl,
        series = series,
        durationInSeconds = durationInSeconds,
        hasAudio = hasAudio,
        updatedAtMillis = updatedAtMillis,
        addedAtMillis = addedAtMillis,
    )

internal fun AudiobookDetailEntity.toAudiobook(): Audiobook =
    Audiobook(
        id = audiobookId,
        libraryId = libraryId,
        title = title.ifEmpty { null },
        author = savedAuthor(author),
        coverUrl = coverUrl,
        series = series,
        durationInSeconds = durationInSeconds,
        updatedAtMillis = updatedAtMillis,
    )

internal fun AudiobookChapterEntity.toDomain(): AudiobookChapter =
    AudiobookChapter(
        title = title.ifEmpty { null },
        startInSeconds = startInSeconds,
        endInSeconds = endInSeconds,
    )

internal fun AudiobookTrackEntity.toDomain(): AudiobookTrack =
    AudiobookTrack(
        index = trackIndex,
        startOffsetInSeconds = startOffsetInSeconds,
        durationInSeconds = durationInSeconds,
        title = title.ifEmpty { null },
        remoteUrl = remoteUrl,
        mimeType = mimeType,
    )

internal fun AudiobookDetailEntity.toDomain(
    chapters: List<AudiobookChapterEntity>,
    tracks: List<AudiobookTrackEntity>,
): AudiobookDetail =
    AudiobookDetail(
        audiobook = toAudiobook(),
        description = description,
        chapters = chapters.map { it.toDomain() },
        tracks = tracks.map { it.toDomain() },
        refreshedAtMillis = refreshedAtMillis,
        subtitle = subtitle,
        narrators = narrators,
        seriesName = seriesName,
        seriesSequence = seriesSequence,
        genres = genres,
        publishedYear = publishedYear,
        language = language,
        sizeBytes = sizeBytes,
        updatedAtMillis = updatedAtMillis,
    )

/** Earlier versions saved these words for a book without an author: they stay until it's read from the server again. */
private const val SAVED_UNKNOWN_AUTHOR = "Unknown Author"

private fun savedAuthor(author: String): String? = author.takeUnless { it.isEmpty() || it == SAVED_UNKNOWN_AUTHOR }
