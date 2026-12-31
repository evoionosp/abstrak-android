package org.evoionosp.abstrak.presentation.ui.download

import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookTrack
import org.evoionosp.abstrak.domain.download.DownloadScopeCalculator
import org.evoionosp.abstrak.domain.download.model.DownloadStatus
import org.evoionosp.abstrak.domain.download.model.TrackDownload
import org.evoionosp.abstrak.domain.download.usecase.CancelChapterDownloadUseCase
import org.evoionosp.abstrak.domain.download.usecase.DeleteChapterDownloadUseCase
import org.evoionosp.abstrak.domain.download.usecase.DownloadChapterUseCase
import org.evoionosp.abstrak.domain.download.usecase.ObserveBookDownloadsUseCase
import org.evoionosp.abstrak.presentation.ui.action.InFlightActions
import org.evoionosp.abstrak.presentation.ui.message.SnackbarMessage

sealed interface DeleteDownloadTarget {
    /** Null when the server has none. */
    val name: String?
    val bytes: Long

    data class Chapter(
        val index: Int,
        override val name: String?,
        override val bytes: Long,
        /** Other chapters in the same audio files, whose downloads go too. */
        val sharedWith: Int = 0,
        val removesWholeBook: Boolean = false,
    ) : DeleteDownloadTarget

    data class Book(
        override val name: String?,
        override val bytes: Long,
    ) : DeleteDownloadTarget
}

data class ChapterDownloadBook(
    val chapters: List<AudiobookChapter>,
    val tracks: List<AudiobookTrack>,
    val totalSeconds: Double,
    val states: List<DownloadUiState>,
)

class ChapterDownloads
    @Inject
    constructor(
        private val observeBookDownloads: ObserveBookDownloadsUseCase,
        private val downloadChapter: DownloadChapterUseCase,
        private val cancelChapterDownload: CancelChapterDownloadUseCase,
        private val deleteChapterDownload: DeleteChapterDownloadUseCase,
        private val scopeCalculator: DownloadScopeCalculator,
    ) {
        private val feedback = Channel<SnackbarMessage>(Channel.BUFFERED)

        /** What couldn't be done, shown in the chapters sheet while it's open. */
        val messages: Flow<SnackbarMessage> = feedback.receiveAsFlow()

        fun observe(audiobookId: String): Flow<List<TrackDownload>> = observeBookDownloads(audiobookId)

        fun states(
            chapters: List<AudiobookChapter>,
            tracks: List<AudiobookTrack>,
            downloads: List<TrackDownload>,
            totalSeconds: Double,
        ): List<DownloadUiState> = chapterDownloadUiStates(chapters, tracks, downloads, totalSeconds, scopeCalculator)

        /**
         * A delete only returns its target, for the screen to confirm before calling [delete]. A download or cancel
         * runs through [actions], so the chapter's button ignores taps while it runs and as it turns into the other.
         */
        fun onAction(
            actions: InFlightActions<Any>,
            libraryId: String,
            audiobookId: String,
            action: ChapterDownloadAction,
            book: ChapterDownloadBook,
        ): DeleteDownloadTarget.Chapter? {
            val key = ChapterKey(audiobookId, action.index)
            when (action) {
                is ChapterDownloadAction.Download -> {
                    actions.launch(key, InFlightActions.SETTLE_MILLIS) {
                        DownloadRequest.DOWNLOAD.run(audiobookId, feedback::trySend) {
                            downloadChapter(libraryId, audiobookId, action.index)
                        }
                    }
                }

                is ChapterDownloadAction.Cancel -> {
                    actions.launch(key, InFlightActions.SETTLE_MILLIS) {
                        DownloadRequest.CANCEL.run(audiobookId, feedback::trySend) {
                            cancelChapterDownload(libraryId, audiobookId, action.index)
                        }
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

        /** [signInKey]: the sign-in it was asked under, for a delete that a later sign-in must not lose data to. */
        suspend fun delete(
            libraryId: String,
            audiobookId: String,
            chapterIndex: Int,
            signInKey: String? = null,
        ) {
            DownloadRequest.DELETE.run(audiobookId, feedback::trySend) {
                deleteChapterDownload(libraryId, audiobookId, chapterIndex, signInKey)
            }
        }

        private data class ChapterKey(
            val audiobookId: String,
            val index: Int,
        )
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
