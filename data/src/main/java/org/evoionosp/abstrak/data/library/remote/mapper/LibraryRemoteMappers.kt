package org.evoionosp.abstrak.data.library.remote.mapper
import java.util.Locale
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookChapterEntity
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookDetailEntity
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookEntity
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookTrackEntity
import org.evoionosp.abstrak.data.audiobook.local.entity.ContinueListeningEntity
import org.evoionosp.abstrak.data.library.local.entity.LibraryEntity
import org.evoionosp.abstrak.data.library.remote.dto.LibraryDto
import org.evoionosp.abstrak.data.library.remote.dto.LibraryItemDto
import org.evoionosp.abstrak.data.library.remote.dto.LibraryItemMetadataDto
import org.evoionosp.abstrak.data.network.UrlUtils
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook

internal fun LibraryDto.toEntity(isSelected: Boolean): LibraryEntity? {
    val idValue = id.orEmpty()
    if (idValue.isBlank()) return null
    return LibraryEntity(
        id = idValue,
        name = name.orEmpty().ifBlank { "Library" },
        displayOrder = displayOrder ?: Int.MAX_VALUE,
        isSelected = isSelected,
    )
}

internal fun LibraryDto.isAudiobookLibrary(): Boolean = mediaType.orEmpty().lowercase(Locale.US) == "book"

internal fun LibraryItemDto.toEntity(
    baseUrl: String,
    fallbackLibraryId: String,
): AudiobookEntity? {
    if (mediaType.orEmpty().lowercase(Locale.US) != "book") {
        return null
    }
    val idValue = id.orEmpty()
    if (idValue.isBlank()) return null
    val metadata = media?.metadata
    val titleValue = metadata?.title.orEmpty().ifBlank { "Untitled" }
    val authorValue = metadata?.displayAuthorName().orEmpty().ifBlank { Audiobook.UNKNOWN_AUTHOR }
    val normalizedBaseUrl = UrlUtils.normalizeBaseUrl(baseUrl)
    val coverUrl = "${normalizedBaseUrl}api/items/$idValue/cover?width=400&format=webp"
    return AudiobookEntity(
        id = idValue,
        libraryId = libraryId ?: fallbackLibraryId,
        title = titleValue,
        author = authorValue,
        coverUrl = coverUrl,
        series = metadata?.seriesName ?: metadata?.series?.firstOrNull()?.name,
        durationInSeconds = media?.durationInSeconds?.toLong(),
        hasAudio = hasAudio(),
    )
}

internal fun LibraryItemDto.hasAudio(): Boolean {
    val media = media ?: return true
    return media.numTracks?.let { it > 0 }
        ?: media.tracks?.isNotEmpty()
        ?: media.durationInSeconds?.let { it > 0f }
        ?: true
}

internal fun LibraryItemDto.toDetailEntity(
    baseUrl: String,
    fallbackLibraryId: String,
    refreshedAtMillis: Long,
): AudiobookDetailEntity? {
    val summary =
        toEntity(
            baseUrl = baseUrl,
            fallbackLibraryId = fallbackLibraryId,
        ) ?: return null
    return AudiobookDetailEntity(
        audiobookId = summary.id,
        libraryId = summary.libraryId,
        title = summary.title,
        author = summary.author,
        coverUrl = summary.coverUrl,
        series = summary.series,
        durationInSeconds = summary.durationInSeconds,
        description = media?.metadata?.storedDescription(),
        refreshedAtMillis = refreshedAtMillis,
        subtitle =
            media
                ?.metadata
                ?.subtitle
                ?.trim()
                ?.takeIf { it.isNotEmpty() },
        narrators = media?.metadata?.narratorList().orEmpty(),
        seriesName = media?.metadata?.seriesParts()?.first,
        seriesSequence = media?.metadata?.seriesParts()?.second,
        genres =
            media
                ?.metadata
                ?.genres
                .orEmpty()
                .map { it.trim() }
                .filter { it.isNotEmpty() },
        publishedYear =
            media
                ?.metadata
                ?.publishedYear
                ?.trim()
                ?.takeIf { it.isNotEmpty() && it != "0" },
        language =
            media
                ?.metadata
                ?.language
                ?.trim()
                ?.takeIf { it.isNotEmpty() },
        // the audio files' size; the whole item's (cover, ebook files) only when the server leaves it out
        sizeBytes = (media?.size ?: size)?.takeIf { it > 0L },
    )
}

/** The narrators as a list, from the expanded list or else the joined name. */
private fun LibraryItemMetadataDto.narratorList(): List<String> =
    (narrators ?: narratorName?.split(",").orEmpty())
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()

private val SERIES_WITH_SEQUENCE = Regex("""^(.*\S)\s+#(\S+)$""")

/** The first series' name and number in it ("7"), from the expanded series or else "Name #7". */
private fun LibraryItemMetadataDto.seriesParts(): Pair<String, String?>? {
    series?.firstOrNull { !it.name.isNullOrBlank() }?.let { first ->
        return first.name!!.trim() to first.sequence?.trim()?.takeIf { it.isNotEmpty() }
    }
    val joined = seriesName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val match = SERIES_WITH_SEQUENCE.matchEntire(joined) ?: return joined to null
    return match.groupValues[1] to match.groupValues[2]
}

/**
 * The description as the server keeps it, HTML for most books (Book Details draws its paragraphs,
 * lists, bold and links), else the server's plain version; none when neither has text to show.
 */
private fun LibraryItemMetadataDto.storedDescription(): String? =
    description?.trim()?.takeIf { it.hasVisibleText() } ?: descriptionPlain?.trim()?.takeIf { it.isNotEmpty() }

// a tag starts with a letter (or /letter) right after '<', so "a < b" in the text stays text
private val ANY_TAG = Regex("""</?[a-zA-Z][^>]*>|<!--.*?-->""", RegexOption.DOT_MATCHES_ALL)
private val NO_BREAK_SPACE = Regex("""&nbsp;|&#160;|&#xA0;""", RegexOption.IGNORE_CASE)

/** Whether the HTML has something to read once its tags are gone, more than empty paragraphs and spaces. */
private fun String.hasVisibleText(): Boolean = replace(ANY_TAG, "").replace(NO_BREAK_SPACE, " ").isNotBlank()

internal fun LibraryItemDto.toChapterEntities(audiobookId: String): List<AudiobookChapterEntity> =
    media
        ?.chapters
        .orEmpty()
        .mapIndexed { index, chapter ->
            AudiobookChapterEntity(
                audiobookId = audiobookId,
                chapterIndex = index,
                title = chapter.title.orEmpty().ifBlank { "Chapter ${index + 1}" },
                startInSeconds = chapter.startInSeconds?.toLong() ?: 0L,
                endInSeconds = chapter.endInSeconds?.toLong(),
            )
        }.sortedBy { it.startInSeconds }
        .mapIndexed { index, chapter -> chapter.copy(chapterIndex = index) }

internal fun LibraryItemDto.toTrackEntities(
    baseUrl: String,
    audiobookId: String,
): List<AudiobookTrackEntity> {
    val normalizedBaseUrl = UrlUtils.normalizeBaseUrl(baseUrl)
    return media
        ?.tracks
        .orEmpty()
        .filter { !it.contentUrl.isNullOrBlank() }
        .mapIndexed { fallbackIndex, track ->
            val trackIndex = track.index ?: fallbackIndex
            AudiobookTrackEntity(
                audiobookId = audiobookId,
                trackIndex = trackIndex,
                startOffsetInSeconds = track.startOffsetInSeconds?.toLong() ?: 0L,
                durationInSeconds = track.durationInSeconds?.toLong() ?: 0L,
                title = track.title.orEmpty().ifBlank { "Track ${fallbackIndex + 1}" },
                remoteUrl = normalizedBaseUrl + track.contentUrl.orEmpty().removePrefix("/"),
                mimeType = track.mimeType,
            )
        }.sortedBy { it.trackIndex }
}

internal fun LibraryItemDto.toContinueListeningEntity(fallbackLibraryId: String): ContinueListeningEntity? {
    val idValue = id.orEmpty()
    if (idValue.isBlank()) return null
    if (mediaType.orEmpty().lowercase(Locale.US) != "book") return null
    if (!hasAudio()) return null
    return ContinueListeningEntity(
        audiobookId = idValue,
        libraryId = libraryId ?: fallbackLibraryId,
        progressLastUpdateMillis = progressLastUpdateMillis ?: 0L,
        currentTimeSeconds = userMediaProgress?.currentTime,
    )
}

/**
 * The authors as the server joins them, "Terry Pratchett, Neil Gaiman". Only from a server that
 * sends just the last-name-first form is that turned round, which reads right for one author.
 */
private fun LibraryItemMetadataDto.displayAuthorName(): String =
    authorName?.trim()?.takeIf { it.isNotEmpty() }
        ?: authorNameLF.orEmpty().toDisplayAuthorName()

private fun String.toDisplayAuthorName(): String {
    val trimmed = trim()
    val commaIndex = trimmed.indexOf(',')
    if (commaIndex <= 0 || commaIndex >= trimmed.lastIndex) {
        return trimmed
    }
    val lastName = trimmed.substring(0, commaIndex).trim()
    val firstName = trimmed.substring(commaIndex + 1).trim()
    if (firstName.isBlank() || lastName.isBlank()) {
        return trimmed
    }
    return "$firstName $lastName"
}
