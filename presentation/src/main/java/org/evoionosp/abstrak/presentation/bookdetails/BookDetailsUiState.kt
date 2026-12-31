package org.evoionosp.abstrak.presentation.bookdetails

import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookDetail
import org.evoionosp.abstrak.domain.bookmark.model.Bookmark
import org.evoionosp.abstrak.presentation.ui.book.PlayFrom
import org.evoionosp.abstrak.presentation.ui.download.DeleteDownloadTarget
import org.evoionosp.abstrak.presentation.ui.download.DownloadUiState
import org.evoionosp.abstrak.presentation.ui.model.creditedAuthorNames

data class BookInfo(
    val description: String? = null,
    val subtitle: String? = null,
    val narrators: List<String> = emptyList(),
    val seriesName: String? = null,
    val seriesSequence: String? = null,
    val genres: List<String> = emptyList(),
    val publishedYear: String? = null,
    val language: String? = null,
    /** What the book takes on the server, in bytes: its audio files, and its ebook file if it has one. */
    val sizeBytes: Long? = null,
)

/** The book's details: its description, chapters, narrators, series and the rest the catalog doesn't hold. */
enum class DetailsState {
    LOADING,
    LOADED,

    /** Not on the device, and the server couldn't send them. */
    UNAVAILABLE,
}

/** Why the server is out of the page's reach: no connection, or offline mode on. */
enum class Offline {
    NO_CONNECTION,
    OFFLINE_MODE,
}

data class BookDetailsUiState(
    val audiobook: Audiobook? = null,
    val info: BookInfo = BookInfo(),
    val chapters: List<AudiobookChapter> = emptyList(),
    val bookmarks: List<Bookmark> = emptyList(),
    val progressSeconds: Double = 0.0,
    val isFinished: Boolean = false,
    /** When the book was finished, Unix epoch milliseconds, if it is and that's known. */
    val finishedAtMillis: Long? = null,
    /** Whether this book is the one loaded in the player. */
    val isPlayingBook: Boolean = false,
    val isPlaying: Boolean = false,
    val currentChapterIndex: Int = -1,
    val totalSeconds: Double = 0.0,
    val chapterDownloads: List<DownloadUiState> = emptyList(),
    val bookDownload: DownloadUiState = DownloadUiState(),
    val pendingDelete: DeleteDownloadTarget? = null,
    /** A chapter or bookmark to play from once the listener confirms leaving their place. */
    val pendingPlayFrom: PlayFrom? = null,
    val bookmarkToRename: Bookmark? = null,
    /** Nothing to show: the book isn't on the device yet, and the server couldn't send it. */
    val loadFailed: Boolean = false,
    /** Whether the details the server sends for the book are here: until then the page shows the catalog's copy. */
    val details: DetailsState = DetailsState.LOADING,
    /** Mark finished, Reset progress or Mark not finished is saving, or just did: their buttons wait meanwhile. */
    val isChangingPlace: Boolean = false,
    /** The download delete asked about is under way: its dialog shows progress until it's done. */
    val isDeletingDownload: Boolean = false,
    /** Why what needs the server can't be done now; null while it can, and until that's known. */
    val offline: Offline? = null,
    /** Whether some of the book is downloaded and can play, offline too. */
    val hasDownloadedAudio: Boolean = false,
) {
    /** Play, and playing from a chapter or a bookmark: offline, only a book with something downloaded plays. */
    val canPlay: Boolean = offline == null || hasDownloadedAudio

    /** A download needs the server; cancelling or deleting one doesn't. */
    val canDownload: Boolean = offline == null

    val bookProgress: Float =
        when {
            isFinished -> 1f
            totalSeconds > 0 -> (progressSeconds / totalSeconds).toFloat().coerceIn(0f, 1f)
            else -> 0f
        }
    val hasProgress: Boolean = progressSeconds > 0 && !isFinished
    val authors: List<String> = audiobook?.author?.creditedAuthorNames().orEmpty()
    val secondsLeft: Double? =
        totalSeconds
            .takeIf {
                it > 0 && !isFinished
            }?.let { (it - progressSeconds).coerceAtLeast(0.0) }
}

internal fun resolveDetailsProgress(
    isPlayingBook: Boolean,
    livePositionSeconds: Double,
    savedProgressSeconds: Double,
): Double = if (isPlayingBook) livePositionSeconds else savedProgressSeconds

/** The book on the page: the catalog's copy of it, and its details once the device has them. */
internal data class ShownBook(
    val catalogCopy: Audiobook? = null,
    val detail: AudiobookDetail? = null,
    /** Its length as the progress record has it, for a book neither copy has a length of. */
    val recordedSeconds: Double? = null,
) {
    val audiobook: Audiobook? = catalogCopy ?: detail?.audiobook
    val info: BookInfo = detail?.toBookInfo() ?: BookInfo()
    val totalSeconds: Double =
        detail?.totalSeconds
            ?: catalogCopy?.durationInSeconds?.takeIf { it > 0 }?.toDouble()
            ?: recordedSeconds
            ?: 0.0

    /** Whether the catalog has another version of the book than the details are of, or there are none. */
    val hasNewerVersion: Boolean =
        catalogCopy?.updatedAtMillis != null && detail?.isCurrentFor(catalogCopy) != true

    val needsDetail: Boolean = detail == null || hasNewerVersion
}

private fun AudiobookDetail.toBookInfo(): BookInfo =
    BookInfo(
        description = description,
        subtitle = subtitle,
        narrators = narrators,
        seriesName = seriesName,
        seriesSequence = seriesSequence,
        genres = genres,
        publishedYear = publishedYear,
        language = language,
        sizeBytes = sizeBytes,
    )
