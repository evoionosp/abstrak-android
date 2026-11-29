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
    val authorValue = metadata?.displayAuthorName().orEmpty().ifBlank { "Unknown Author" }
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

// a tag starts with a letter (or /letter) right after '<', so "a < b" in the text stays text
private val ANY_TAG = Regex("""</?[a-zA-Z][^>]*>|<!--.*?-->""", RegexOption.DOT_MATCHES_ALL)
private val ENTITY = Regex("""&(#[0-9]+|#[xX][0-9a-fA-F]+|[a-zA-Z][a-zA-Z0-9]*);""")
private val NAMED_ENTITIES =
    mapOf(
        "nbsp" to " ",
        "quot" to "\"",
        "apos" to "'",
        "lt" to "<",
        "gt" to ">",
        "amp" to "&",
        "rsquo" to "\u2019",
        "lsquo" to "\u2018",
        "rdquo" to "\u201D",
        "ldquo" to "\u201C",
        "sbquo" to "\u201A",
        "bdquo" to "\u201E",
        "mdash" to "\u2014",
        "ndash" to "\u2013",
        "hellip" to "\u2026",
        "bull" to "\u2022",
        "middot" to "\u00B7",
        "laquo" to "\u00AB",
        "raquo" to "\u00BB",
        "copy" to "\u00A9",
        "reg" to "\u00AE",
        "trade" to "\u2122",
        "deg" to "\u00B0",
        "euro" to "\u20AC",
        "pound" to "\u00A3",
        "times" to "\u00D7",
        "aacute" to "\u00E1",
        "agrave" to "\u00E0",
        "acirc" to "\u00E2",
        "auml" to "\u00E4",
        "aring" to "\u00E5",
        "ccedil" to "\u00E7",
        "eacute" to "\u00E9",
        "egrave" to "\u00E8",
        "ecirc" to "\u00EA",
        "euml" to "\u00EB",
        "iacute" to "\u00ED",
        "igrave" to "\u00EC",
        "icirc" to "\u00EE",
        "iuml" to "\u00EF",
        "ntilde" to "\u00F1",
        "oacute" to "\u00F3",
        "ograve" to "\u00F2",
        "ocirc" to "\u00F4",
        "ouml" to "\u00F6",
        "oslash" to "\u00F8",
        "uacute" to "\u00FA",
        "ugrave" to "\u00F9",
        "ucirc" to "\u00FB",
        "uuml" to "\u00FC",
        "szlig" to "\u00DF",
        "Eacute" to "\u00C9",
        "Auml" to "\u00C4",
        "Ouml" to "\u00D6",
        "Uuml" to "\u00DC",
        "Ntilde" to "\u00D1",
    )

/** Decodes character references in one pass, so "&amp;lt;" becomes "&lt;", not "<"; unknown ones stay as written. */
private fun decodeEntities(text: String): String =
    ENTITY.replace(text) { match ->
        val name = match.groupValues[1]
        when {
            name.startsWith("#x") || name.startsWith("#X") -> name.drop(2).toIntOrNull(16)?.let(::codePointText)
            name.startsWith("#") -> name.drop(1).toIntOrNull()?.let(::codePointText)
            else -> NAMED_ENTITIES[name]
        } ?: match.value
    }

private fun codePointText(codePoint: Int): String? =
    if (Character.isValidCodePoint(codePoint) && codePoint != 0) String(Character.toChars(codePoint)) else null

private val EXTRA_BLANK_LINES = Regex("""\n{3,}""")
private val SPACES = Regex("""[ \t\u00A0]+""")

internal fun htmlToText(html: String): String =
    html
        .replace(LINE_BREAK_TAGS, "\n")
        .replace(LIST_ITEM_TAG, "• ")
        .replace(ANY_TAG, "")
        .let(::decodeEntities)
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
