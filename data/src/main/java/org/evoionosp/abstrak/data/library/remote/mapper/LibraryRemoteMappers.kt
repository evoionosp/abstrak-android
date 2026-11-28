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
    val authorValue =
        metadata
            ?.authorName
            .orEmpty()
            .toDisplayAuthorName()
            .ifBlank { "Unknown Author" }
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
        description = media?.metadata?.readableDescription(),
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
 * The description as plain text with its line breaks. The server keeps it as HTML; its own plain
 * version runs paragraphs together, so it is only the fallback.
 */
private fun LibraryItemMetadataDto.readableDescription(): String? =
    (description?.let(::htmlToText) ?: descriptionPlain?.trim())?.takeIf { it.isNotBlank() }

private val LINE_BREAK_TAGS = Regex("""(?i)<br\s*/?>|</(p|div|li|h[1-6])>""")
private val LIST_ITEM_TAG = Regex("""(?i)<li[^>]*>""")
private val ANY_TAG = Regex("""<[^>]+>""")
private val EXTRA_BLANK_LINES = Regex("""\n{3,}""")
private val SPACES = Regex("""[ \t\u00A0]+""")

internal fun htmlToText(html: String): String =
    html
        .replace(LINE_BREAK_TAGS, "\n")
        .replace(LIST_ITEM_TAG, "• ")
        .replace(ANY_TAG, "")
        .replace("&nbsp;", " ")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&amp;", "&")
        .lines()
        .joinToString("\n") { it.replace(SPACES, " ").trim() }
        .replace(EXTRA_BLANK_LINES, "\n\n")
        .trim()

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
