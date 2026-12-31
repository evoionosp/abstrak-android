package org.evoionosp.abstrak.domain.download.usecase
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import org.evoionosp.abstrak.domain.audiobook.repository.AudiobookRepository
import org.evoionosp.abstrak.domain.download.DownloadScopeCalculator
import org.evoionosp.abstrak.domain.download.repository.DownloadRepository
import org.evoionosp.abstrak.domain.settings.AppSettingsStore

sealed interface DownloadChapterResult {
    data class Enqueued(
        val trackCount: Int,
    ) : DownloadChapterResult

    data object AlreadyComplete : DownloadChapterResult

    data object UnknownChapter : DownloadChapterResult

    data object NoPlayableTracks : DownloadChapterResult
}

class DownloadChapterUseCase
    @Inject
    constructor(
        private val audiobookRepository: AudiobookRepository,
        private val downloadRepository: DownloadRepository,
        private val scopeCalculator: DownloadScopeCalculator,
        private val appSettingsStore: AppSettingsStore,
    ) {
        suspend operator fun invoke(
            libraryId: String,
            audiobookId: String,
            chapterIndex: Int,
        ): DownloadChapterResult {
            val detail = audiobookRepository.observeAudiobookDetail(libraryId, audiobookId).first()
            if (detail == null || detail.tracks.isEmpty()) return DownloadChapterResult.NoPlayableTracks
            if (chapterIndex !in detail.chapters.indices) return DownloadChapterResult.UnknownChapter
            val indexes =
                scopeCalculator.chapterTrackIndexes(
                    detail = detail,
                    chapterIndex = chapterIndex,
                    completedTrackIndexes = downloadRepository.usableTrackIndexes(audiobookId),
                )
            if (indexes.isEmpty()) return DownloadChapterResult.AlreadyComplete
            downloadRepository.enqueueTracks(
                audiobookId = audiobookId,
                trackIndexes = indexes,
                wifiOnly = appSettingsStore.settings.first().downloadWifiOnly,
            )
            return DownloadChapterResult.Enqueued(indexes.size)
        }
    }
