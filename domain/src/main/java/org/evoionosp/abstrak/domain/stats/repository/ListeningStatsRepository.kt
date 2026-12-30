package org.evoionosp.abstrak.domain.stats.repository

import kotlinx.coroutines.flow.Flow
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.stats.model.ListeningHistory
import org.evoionosp.abstrak.domain.stats.model.ListeningSession

interface ListeningStatsRepository {
    /**
     * The device's copy of the signed-in account's listening, with what the server doesn't have yet added; null until the
     * server has answered once.
     */
    fun observeHistory(): Flow<ListeningHistory?>

    /** Reads the account's listening from the server into the device's copy. */
    suspend fun refreshHistory(
        baseUrl: String,
        accessToken: String,
    ): DomainResult<Unit>

    /** Sends [sessions], which leave the device's store once the server has them or turns them down for good. */
    suspend fun sendSessions(
        baseUrl: String,
        accessToken: String,
        sessions: List<ListeningSession>,
    ): DomainResult<Unit>
}
