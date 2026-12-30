package org.evoionosp.abstrak.domain.stats.usecase

import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.evoionosp.abstrak.domain.session.AccountDataLock
import org.evoionosp.abstrak.domain.session.SessionStore
import org.evoionosp.abstrak.domain.stats.model.Heard
import org.evoionosp.abstrak.domain.stats.model.ListeningSession
import org.evoionosp.abstrak.domain.stats.repository.ListeningSessionStore
import org.evoionosp.abstrak.domain.stats.sync.ListeningSyncScheduler

/**
 * Keeps the time listened on the device, in sessions the server can count. One goes on through short pauses. It ends
 * with its book or its day, with a pause of [PAUSE_MILLIS], or after [MOST_MILLIS] of listening, and only then is it
 * sent: Audiobookshelf dates a session it gets a second time anew, by its own clock.
 */
@Singleton
class RecordListeningUseCase
    internal constructor(
        private val store: ListeningSessionStore,
        private val scheduler: ListeningSyncScheduler,
        private val sessionStore: SessionStore,
        private val accountDataLock: AccountDataLock,
        private val zone: () -> ZoneId,
    ) {
        @Inject
        constructor(
            store: ListeningSessionStore,
            scheduler: ListeningSyncScheduler,
            sessionStore: SessionStore,
            accountDataLock: AccountDataLock,
        ) : this(store, scheduler, sessionStore, accountDataLock, ZoneId::systemDefault)

        private val mutex = Mutex()

        /** The session going on, in memory only until it's long enough to count. */
        private var current: ListeningSession? = null

        suspend operator fun invoke(heard: Heard) {
            var hasEnded = false
            var isPaused = false
            mutex.withLock {
                val before = current
                val now = if (heard.millis > 0L) sessionWith(heard) else before
                if (now != before && now?.counts == true && !keep(now, heard.accountKey)) {
                    current = null
                    return
                }
                current = now.takeUnless { heard.then == Heard.Then.ENDED }
                hasEnded = listOfNotNull(before, now).any { it.counts && it.id != current?.id }
                isPaused = heard.then == Heard.Then.PAUSED && current?.counts == true
            }
            if (hasEnded) scheduler.schedule()
            if (isPaused) scheduler.scheduleAfterPause()
        }

        /** The kept sessions that have ended by [nowMillis], or all of them, the one going on ended by it. */
        internal suspend fun ended(
            nowMillis: Long,
            endCurrent: Boolean = false,
        ): List<ListeningSession> =
            mutex.withLock {
                if (endCurrent || current?.pausedTooLong(nowMillis) == true) current = null
                store.getAll().filter { it.id != current?.id }
            }

        private fun sessionWith(heard: Heard): ListeningSession {
            val session = current?.takeIf { it.goesOnWith(heard) } ?: startedBy(heard)
            return session.copy(
                updatedAtMillis = heard.atMillis,
                currentSeconds = heard.toSeconds,
                listenedMillis = session.listenedMillis + heard.millis,
            )
        }

        /** Whether the listening is still the account's whose data is on the device. */
        private suspend fun keep(
            session: ListeningSession,
            accountKey: String,
        ): Boolean =
            accountDataLock.withLock {
                (sessionStore.dataOwner() == accountKey).also { isOwner -> if (isOwner) store.put(session) }
            }

        private fun ListeningSession.goesOnWith(heard: Heard): Boolean =
            audiobookId == heard.audiobookId &&
                date == dateOf(heard.atMillis) &&
                listenedMillis < MOST_MILLIS &&
                !pausedTooLong(heard.atMillis - heard.millis)

        /** A clock set back since says nothing of the pause, so the session ends. */
        private fun ListeningSession.pausedTooLong(nowMillis: Long): Boolean =
            nowMillis - updatedAtMillis !in -CLOCK_SLACK_MILLIS until PAUSE_MILLIS

        private fun startedBy(heard: Heard) =
            ListeningSession(
                id = UUID.randomUUID().toString(),
                libraryId = heard.libraryId,
                audiobookId = heard.audiobookId,
                date = dateOf(heard.atMillis),
                startedAtMillis = heard.atMillis - heard.millis,
                updatedAtMillis = heard.atMillis,
                startSeconds = heard.fromSeconds,
                currentSeconds = heard.toSeconds,
                listenedMillis = 0L,
            )

        private fun dateOf(millis: Long) = Instant.ofEpochMilli(millis).atZone(zone()).toLocalDate()

        companion object {
            const val PAUSE_MILLIS = 5 * 60 * 1000L
            internal const val MOST_MILLIS = 60 * 60 * 1000L
            private const val CLOCK_SLACK_MILLIS = 2_000L
        }
    }
