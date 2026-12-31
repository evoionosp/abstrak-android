package org.evoionosp.abstrak.domain.download.usecase
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import org.evoionosp.abstrak.domain.audiobook.repository.AudiobookRepository
import org.evoionosp.abstrak.domain.download.DownloadScopeCalculator
import org.evoionosp.abstrak.domain.download.repository.DownloadRepository

sealed interface DeleteChapterDownloadResult {
    data class Deleted(
        val trackCount: Int,
    ) : DeleteChapterDownloadResult

    data object UnknownChapter : DeleteChapterDownloadResult

    data object NoPlayableTracks : DeleteChapterDownloadResult
}

class DeleteChapterDownloadUseCase
    @Inject
    constructor(
        private val audiobookRepository: AudiobookRepository,
        private val downloadRepository: DownloadRepository,
        private val scopeCalculator: DownloadScopeCalculator,
    ) {
        /** [signInKey] is the sign-in the delete was asked under: nothing goes once another took over. */
        suspend operator fun invoke(
            libraryId: String,
            audiobookId: String,
            chapterIndex: Int,
            signInKey: String? = null,
        ): DeleteChapterDownloadResult {
            val detail = audiobookRepository.observeAudiobookDetail(libraryId, audiobookId).first()
            if (detail == null || detail.tracks.isEmpty()) return DeleteChapterDownloadResult.NoPlayableTracks
            if (chapterIndex !in detail.chapters.indices) return DeleteChapterDownloadResult.UnknownChapter
            val indexes = scopeCalculator.chapterTrackIndexes(detail, chapterIndex)
            downloadRepository.deleteTracks(audiobookId, indexes, signInKey)
            return DeleteChapterDownloadResult.Deleted(indexes.size)
        }
    }
