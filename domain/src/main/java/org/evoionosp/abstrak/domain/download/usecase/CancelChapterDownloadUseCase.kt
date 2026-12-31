package org.evoionosp.abstrak.domain.download.usecase
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import org.evoionosp.abstrak.domain.audiobook.repository.AudiobookRepository
import org.evoionosp.abstrak.domain.download.DownloadScopeCalculator
import org.evoionosp.abstrak.domain.download.repository.DownloadRepository

sealed interface CancelChapterDownloadResult {
    data class Cancelled(
        val trackCount: Int,
    ) : CancelChapterDownloadResult

    data object UnknownChapter : CancelChapterDownloadResult

    data object NoPlayableTracks : CancelChapterDownloadResult
}

class CancelChapterDownloadUseCase
    @Inject
    constructor(
        private val audiobookRepository: AudiobookRepository,
        private val downloadRepository: DownloadRepository,
        private val scopeCalculator: DownloadScopeCalculator,
    ) {
        suspend operator fun invoke(
            libraryId: String,
            audiobookId: String,
            chapterIndex: Int,
        ): CancelChapterDownloadResult {
            val detail = audiobookRepository.observeAudiobookDetail(libraryId, audiobookId).first()
            if (detail == null || detail.tracks.isEmpty()) return CancelChapterDownloadResult.NoPlayableTracks
            if (chapterIndex !in detail.chapters.indices) return CancelChapterDownloadResult.UnknownChapter
            val indexes = scopeCalculator.chapterTrackIndexes(detail, chapterIndex)
            downloadRepository.cancelTracks(audiobookId, indexes)
            return CancelChapterDownloadResult.Cancelled(indexes.size)
        }
    }
