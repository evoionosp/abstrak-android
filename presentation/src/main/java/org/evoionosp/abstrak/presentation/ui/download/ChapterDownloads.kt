package org.evoionosp.abstrak.presentation.ui.download

import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookTrack
import org.evoionosp.abstrak.domain.download.DownloadScopeCalculator
import org.evoionosp.abstrak.domain.download.model.DownloadStatus
import org.evoionosp.abstrak.domain.download.model.TrackDownload
import org.evoionosp.abstrak.domain.download.usecase.CancelChapterDownloadUseCase
import org.evoionosp.abstrak.domain.download.usecase.DeleteChapterDownloadUseCase
import org.evoionosp.abstrak.domain.download.usecase.DownloadChapterUseCase
import org.evoionosp.abstrak.domain.download.usecase.ObserveBookDownloadsUseCase

/** A download the listener is asked to confirm deleting: one chapter's, or the whole book's. */
sealed interface DeleteDownloadTarget {
    val name: String
    val bytes: Long

    data class Chapter(
        val index: Int,
        override val name: String,
        override val bytes: Long,
        /** Other chapters in the same audio files, whose downloads go too. */
        val sharedWith: Int = 0,
        /** The chapter's file is the whole book's, so deleting it deletes the book's download. */
        val removesWholeBook: Boolean = false,
    ) : DeleteDownloadTarget

    data class Book(
        override val name: String,
        override val bytes: Long,
    ) : DeleteDownloadTarget
}

/** What a chapter download action needs to know about the book: its chapters, tracks, length and download states. */
data class ChapterDownloadBook(
    val chapters: List<AudiobookChapter>,
    val tracks: List<AudiobookTrack>,
    val totalSeconds: Double,
    val states: List<DownloadUiState>,
)

/**
 * Downloading a book's chapters one at a time, the same on Book Details and in Now Playing: each
 * chapter's download state, and downloading, cancelling or deleting one.
 */
class ChapterDownloads
    @Inject
    constructor(
        private val observeBookDownloads: ObserveBookDownloadsUseCase,
        private val downloadChapter: DownloadChapterUseCase,
        private val cancelChapterDownload: CancelChapterDownloadUseCase,
        private val deleteChapterDownload: DeleteChapterDownloadUseCase,
        private val scopeCalculator: DownloadScopeCalculator,
    ) {
        /** The book's track downloads, as they change. */
        fun observe(audiobookId: String): Flow<List<TrackDownload>> = observeBookDownloads(audiobookId)

        /** Each chapter's download button. */
        fun states(
            chapters: List<AudiobookChapter>,
            tracks: List<AudiobookTrack>,
            downloads: List<TrackDownload>,
            totalSeconds: Double,
        ): List<DownloadUiState> = chapterDownloadUiStates(chapters, tracks, downloads, totalSeconds, scopeCalculator)

        /**
         * Carries out [action] for the book in [scope]: a download or a cancel starts at once, while
         * a delete only returns what it would remove, for the screen to confirm before [delete].
         */
        fun onAction(
            scope: CoroutineScope,
            libraryId: String,
            audiobookId: String,
            action: ChapterDownloadAction,
            book: ChapterDownloadBook,
        ): DeleteDownloadTarget.Chapter? {
            when (action) {
                is ChapterDownloadAction.Download -> {
                    scope.launch {
                        downloadChapter(
                            libraryId = libraryId,
                            audiobookId = audiobookId,
                            chapterIndex = action.index,
                        )
                    }
                }

                is ChapterDownloadAction.Cancel -> {
                    scope.launch {
                        cancelChapterDownload(
                            libraryId = libraryId,
                            audiobookId = audiobookId,
                            chapterIndex = action.index,
                        )
                    }
                }

                is ChapterDownloadAction.Delete -> {
                    val chapter = book.chapters.getOrNull(action.index) ?: return null
                    val bytes = book.states.getOrNull(action.index)?.downloadedBytes ?: 0L
                    val files = trackIndexes(action.index, book)
                    // deleting removes whole files, and every chapter in them loses its download too
                    val sharing =
                        book.chapters.indices.count {
                            it != action.index &&
                                trackIndexes(it, book).any(files::contains)
                        }
                    return DeleteDownloadTarget.Chapter(
                        index = action.index,
                        name = chapter.title,
                        bytes = bytes,
                        sharedWith = sharing,
                        removesWholeBook = sharing > 0 && sharing == book.chapters.size - 1,
                    )
                }
            }
            return null
        }

        private fun trackIndexes(
            chapterIndex: Int,
            book: ChapterDownloadBook,
        ): List<Int> = scopeCalculator.chapterTrackIndexes(chapterIndex, book.chapters, book.tracks, book.totalSeconds)

        /** Deletes the chapter's downloaded files, once the listener has confirmed. */
        suspend fun delete(
            libraryId: String,
            audiobookId: String,
            chapterIndex: Int,
        ) {
            deleteChapterDownload(libraryId = libraryId, audiobookId = audiobookId, chapterIndex = chapterIndex)
        }
    }

internal val ACTIVE_DOWNLOAD_STATUSES = setOf(DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING)

internal fun chapterDownloadUiStates(
    chapters: List<AudiobookChapter>,
    tracks: List<AudiobookTrack>,
    downloads: List<TrackDownload>,
    totalSeconds: Double,
    calculator: DownloadScopeCalculator,
): List<DownloadUiState> =
    chapters.indices.map { index ->
        val overlapping =
            calculator.chapterTrackIndexes(
                chapterIndex = index,
                chapters = chapters,
                tracks = tracks,
                totalDurationSeconds = totalSeconds,
            )
        val rows = downloads.filter { it.trackIndex in overlapping }
        when {
            overlapping.isEmpty() || rows.isEmpty() -> {
                DownloadUiState()
            }

            rows.size == overlapping.size && rows.all { it.status == DownloadStatus.COMPLETED } -> {
                DownloadUiState(
                    status = DownloadButtonStatus.DOWNLOADED,
                    downloadedBytes = rows.sumOf { it.bytesDownloaded },
                )
            }

            rows.any { it.status in ACTIVE_DOWNLOAD_STATUSES } -> {
                DownloadUiState(
                    status = DownloadButtonStatus.DOWNLOADING,
                    progressFraction = combinedDownloadProgress(rows),
                    downloadedBytes = rows.sumOf { it.bytesDownloaded },
                )
            }

            else -> {
                DownloadUiState(downloadedBytes = rows.sumOf { it.bytesDownloaded })
            }
        }
    }

/** How far [rows] are together, by bytes; unknown while any total is. */
internal fun combinedDownloadProgress(rows: List<TrackDownload>): Float? {
    var total = 0L
    var downloaded = 0L
    rows.forEach { row ->
        total += row.totalBytes ?: return null
        downloaded += row.bytesDownloaded
    }
    if (total <= 0) return null
    return (downloaded.toFloat() / total).coerceIn(0f, 1f)
}
