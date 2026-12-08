package org.evoionosp.abstrak.domain.audiobook.usecase
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import org.evoionosp.abstrak.domain.audiobook.repository.AudiobookRepository
import org.evoionosp.abstrak.domain.library.model.DomainResult

/**
 * Brings a book's details from the server, unless the device's are of the book as the catalog last found it: the
 * library's sync brings when the server last changed each book, so details of that same version have nothing new.
 */
class RefreshAudiobookDetailUseCase
    @Inject
    constructor(
        private val audiobookRepository: AudiobookRepository,
    ) {
        suspend operator fun invoke(
            baseUrl: String,
            accessToken: String,
            libraryId: String,
            audiobookId: String,
        ): DomainResult<Unit> {
            val onDevice = audiobookRepository.observeAudiobookDetail(libraryId, audiobookId).first()
            val catalogCopy = audiobookRepository.observeAudiobook(libraryId, audiobookId).first()
            if (onDevice?.isCurrentFor(catalogCopy) == true) return DomainResult.Success(Unit)
            return audiobookRepository.refreshAudiobookDetail(
                baseUrl = baseUrl,
                accessToken = accessToken,
                libraryId = libraryId,
                audiobookId = audiobookId,
            )
        }
    }
