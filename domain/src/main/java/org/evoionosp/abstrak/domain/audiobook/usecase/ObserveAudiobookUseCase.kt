package org.evoionosp.abstrak.domain.audiobook.usecase
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.repository.AudiobookRepository

/** A book as the catalog has it, without the details the server sends when it's opened. */
class ObserveAudiobookUseCase
    @Inject
    constructor(
        private val audiobookRepository: AudiobookRepository,
    ) {
        operator fun invoke(
            libraryId: String,
            audiobookId: String,
        ): Flow<Audiobook?> = audiobookRepository.observeAudiobook(libraryId, audiobookId)
    }
