package org.evoionosp.abstrak.data.stats.local

import java.time.LocalDate
import javax.inject.Inject
import org.evoionosp.abstrak.domain.stats.model.ListeningSession
import org.evoionosp.abstrak.domain.stats.repository.ListeningSessionStore

class ListeningSessionStoreImpl
    @Inject
    constructor(
        private val dao: ListeningSessionDao,
    ) : ListeningSessionStore {
        override suspend fun put(session: ListeningSession) =
            dao.upsert(
                with(session) {
                    ListeningSessionEntity(
                        id = id,
                        libraryId = libraryId,
                        audiobookId = audiobookId,
                        date = date.toString(),
                        startedAtMillis = startedAtMillis,
                        updatedAtMillis = updatedAtMillis,
                        startSeconds = startSeconds,
                        currentSeconds = currentSeconds,
                        listenedMillis = listenedMillis,
                    )
                },
            )

        override suspend fun getAll(): List<ListeningSession> = dao.getAll().map { it.toDomain() }
    }

internal fun ListeningSessionEntity.toDomain() =
    ListeningSession(
        id = id,
        libraryId = libraryId,
        audiobookId = audiobookId,
        date = LocalDate.parse(date),
        startedAtMillis = startedAtMillis,
        updatedAtMillis = updatedAtMillis,
        startSeconds = startSeconds,
        currentSeconds = currentSeconds,
        listenedMillis = listenedMillis,
    )
