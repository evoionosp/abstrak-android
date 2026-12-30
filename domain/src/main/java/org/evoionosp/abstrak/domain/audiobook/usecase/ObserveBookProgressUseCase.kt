package org.evoionosp.abstrak.domain.audiobook.usecase
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.repository.AudiobookRepository

/** Where the user is in a book, finished or not, as the device has it: at once and offline, for any book. */
class ObserveBookProgressUseCase
    @Inject
    constructor(
        private val audiobookRepository: AudiobookRepository,
    ) {
        operator fun invoke(audiobookId: String): Flow<PlaybackProgress?> =
            audiobookRepository.observeProgress(audiobookId)
    }
