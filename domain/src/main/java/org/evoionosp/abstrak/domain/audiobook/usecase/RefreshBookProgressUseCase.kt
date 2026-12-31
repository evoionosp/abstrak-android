package org.evoionosp.abstrak.domain.audiobook.usecase

import javax.inject.Inject
import org.evoionosp.abstrak.domain.audiobook.repository.ProgressRepository
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase

/** Asks the server where the user is in a book: the device's record ([ObserveBookProgressUseCase]) takes a newer place. */
class RefreshBookProgressUseCase
    @Inject
    constructor(
        private val progressRepository: ProgressRepository,
        private val getValidSession: GetValidSessionUseCase,
    ) {
        suspend operator fun invoke(audiobookId: String) {
            val session = getValidSession() ?: return
            progressRepository.fetchProgress(session.baseUrl, session.accessToken, audiobookId)
        }
    }
