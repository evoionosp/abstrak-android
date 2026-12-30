package org.evoionosp.abstrak.domain.audiobook.usecase
import javax.inject.Inject
import org.evoionosp.abstrak.domain.audiobook.repository.AudiobookRepository
import org.evoionosp.abstrak.domain.library.model.DomainResult

/** Reads where the user is in every book from the server into the device's records, which Continue Listening shows. */
class RefreshProgressUseCase
    @Inject
    constructor(
        private val audiobookRepository: AudiobookRepository,
    ) {
        suspend operator fun invoke(
            baseUrl: String,
            accessToken: String,
        ): DomainResult<Unit> = audiobookRepository.refreshProgress(baseUrl, accessToken)
    }
