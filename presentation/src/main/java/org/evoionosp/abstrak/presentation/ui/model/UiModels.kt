package org.evoionosp.abstrak.presentation.ui.model
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.library.model.AudiobookLibrary
import org.evoionosp.abstrak.presentation.ui.format.toDurationLabel

/** A book as a card or row draws it; [minutesLeft] is its time left, which the card words for the user's locale. */
data class AudiobookUiModel(
    val id: String,
    val libraryId: String,
    val title: String,
    val author: String,
    val authorNames: List<String>,
    val coverUrl: String,
    val durationInSeconds: Long?,
    val durationLabel: String,
    val progressSeconds: Double?,
    val minutesLeft: Long? = null,
    val hasAudio: Boolean = true,
)

data class LibraryUiModel(
    val id: String,
    val name: String,
    val isSelected: Boolean,
)

fun Audiobook.toUiModel(): AudiobookUiModel {
    val names = author.toAuthorNames()
    return AudiobookUiModel(
        id = id,
        libraryId = libraryId,
        title = title,
        author = author,
        authorNames = names,
        coverUrl = coverUrl,
        durationInSeconds = durationInSeconds,
        durationLabel = durationInSeconds?.toDurationLabel() ?: "",
        progressSeconds = progressSeconds,
        minutesLeft = minutesLeft(durationInSeconds, progressSeconds),
        hasAudio = hasAudio,
    )
}

fun AudiobookUiModel.toDomain(): Audiobook =
    Audiobook(
        id = id,
        libraryId = libraryId,
        title = title,
        author = author,
        coverUrl = coverUrl,
        series = null,
        durationInSeconds = durationInSeconds,
        progressSeconds = progressSeconds,
        hasAudio = hasAudio,
    )

fun AudiobookLibrary.toUiModel(): LibraryUiModel =
    LibraryUiModel(
        id = id,
        name = name,
        isSelected = isSelected,
    )

internal fun String.toAuthorNames(): List<String> = authorNames().ifEmpty { listOf(Audiobook.UNKNOWN_AUTHOR) }

/** The names in a book's joined [Audiobook.author] ("A, B"): none for a book the server names no author for. */
internal fun String.creditedAuthorNames(): List<String> = authorNames().filterNot { it == Audiobook.UNKNOWN_AUTHOR }

private fun String.authorNames(): List<String> =
    split(',')
        .map { it.trim() }
        .filter { it.isNotBlank() }

/** Whole minutes left of a book, rounded, at least one; null when it's not started, of no known length or done. */
internal fun minutesLeft(
    durationInSeconds: Long?,
    progressSeconds: Double?,
): Long? {
    if (durationInSeconds == null || progressSeconds == null) return null
    val remainingSeconds = durationInSeconds - progressSeconds
    if (remainingSeconds <= 0) return null
    return Math.round(remainingSeconds / 60.0).coerceAtLeast(1L)
}
