package org.evoionosp.abstrak.presentation.bookdetails

import javax.inject.Inject
import javax.inject.Named
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookDetail
import org.evoionosp.abstrak.domain.download.DownloadScopeCalculator
import org.evoionosp.abstrak.domain.download.model.TrackDownload
import org.evoionosp.abstrak.domain.download.usecase.CancelBookDownloadUseCase
import org.evoionosp.abstrak.domain.download.usecase.DeleteBookDownloadUseCase
import org.evoionosp.abstrak.domain.download.usecase.DownloadBookUseCase
import org.evoionosp.abstrak.presentation.ui.download.ChapterDownloads
import org.evoionosp.abstrak.presentation.ui.download.DeleteDownloadTarget
import org.evoionosp.abstrak.presentation.ui.download.DownloadRequest
import org.evoionosp.abstrak.presentation.ui.download.DownloadUiState
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController

/** The downloads of the book on the page: of the whole book, and [byChapter]. One that can't be done says so. */
class BookDownloads
    @Inject
    constructor(
        val byChapter: ChapterDownloads,
        private val downloadBook: DownloadBookUseCase,
        private val cancelBookDownload: CancelBookDownloadUseCase,
        private val deleteBookDownload: DeleteBookDownloadUseCase,
        private val scopeCalculator: DownloadScopeCalculator,
        private val snackbar: SnackbarController,
        @param:Named("application_scope") private val appScope: CoroutineScope,
        @param:Named("main") private val mainDispatcher: CoroutineDispatcher,
    ) {
        fun observe(audiobookId: String): Flow<List<TrackDownload>> = byChapter.observe(audiobookId)

        fun bookState(
            detail: AudiobookDetail?,
            downloads: List<TrackDownload>,
            positionSeconds: Double,
            isFinished: Boolean,
        ): DownloadUiState =
            bookDownloadUiState(
                chapters = detail?.chapters.orEmpty(),
                tracks = detail?.tracks.orEmpty(),
                downloads = downloads,
                positionSeconds = positionSeconds,
                isFinished = isFinished,
                calculator = scopeCalculator,
            )

        /** Downloads the book from the listener's place on, or all of it once it's finished. */
        suspend fun download(
            libraryId: String,
            audiobookId: String,
            positionSeconds: Double,
            isFinished: Boolean,
        ) = DownloadRequest.DOWNLOAD.run(audiobookId, snackbar::show) {
            downloadBook(libraryId, audiobookId, positionSeconds, isFinished)
        }

        suspend fun cancel(audiobookId: String) =
            DownloadRequest.CANCEL.run(audiobookId, snackbar::show) { cancelBookDownload(audiobookId) }

        /** In the app's scope, so leaving the page doesn't cut it short; [onDone] runs on the main thread. */
        fun delete(
            libraryId: String,
            audiobookId: String,
            target: DeleteDownloadTarget,
            onDone: () -> Unit,
        ): Job =
            appScope.launch(mainDispatcher) {
                when (target) {
                    is DeleteDownloadTarget.Chapter -> {
                        byChapter.delete(libraryId, audiobookId, target.index)
                    }

                    is DeleteDownloadTarget.Book -> {
                        DownloadRequest.DELETE.run(audiobookId, snackbar::show) { deleteBookDownload(audiobookId) }
                    }
                }
                onDone()
            }
    }
