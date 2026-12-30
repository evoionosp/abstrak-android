package org.evoionosp.abstrak.domain.stats.repository

import org.evoionosp.abstrak.domain.stats.model.ListeningSession

/** The listening on this device that the server doesn't have yet. */
interface ListeningSessionStore {
    suspend fun put(session: ListeningSession)

    /** Oldest first. */
    suspend fun getAll(): List<ListeningSession>
}
