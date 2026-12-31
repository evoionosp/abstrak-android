package org.evoionosp.abstrak.domain.stats.usecase

import javax.inject.Inject
import kotlinx.coroutines.flow.first
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.stats.repository.ListeningStatsRepository
import org.evoionosp.abstrak.domain.time.WallClock

/**
 * Reads the listening stats from the server into the device's copy. The server adds up all of the account's listening
 * for each answer, so a copy younger than [FRESH_MILLIS] stays unless the read is forced.
 */
class RefreshListeningStatsUseCase
    @Inject
    constructor(
        private val getValidSession: GetValidSessionUseCase,
        private val repository: ListeningStatsRepository,
        private val clock: WallClock,
    ) {
        /** [force] reads them whatever the copy's age: the user opened their stats, or pulled to refresh. */
        suspend operator fun invoke(force: Boolean): DomainResult<Unit> {
            if (!force && isFresh()) return DomainResult.Success(Unit)
            val session = getValidSession() ?: return DomainResult.Failure(CatalogError.AUTH)
            return repository.refreshHistory(session.baseUrl, session.accessToken)
        }

        private suspend fun isFresh(): Boolean {
            val readAtMillis = repository.observeHistory().first()?.readAtMillis ?: return false
            // a clock set back since then says nothing of the copy's age
            return clock.nowMillis() - readAtMillis in 0 until FRESH_MILLIS
        }

        internal companion object {
            const val FRESH_MILLIS = 15 * 60 * 1000L
        }
    }
