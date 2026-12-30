package org.evoionosp.abstrak.domain.testing

import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import org.evoionosp.abstrak.domain.auth.SessionRefreshCoordinator
import org.evoionosp.abstrak.domain.auth.model.LoginData
import org.evoionosp.abstrak.domain.auth.model.LoginResult
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.session.SessionStore
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.stats.model.ListeningHistory
import org.evoionosp.abstrak.domain.stats.model.ListeningSession
import org.evoionosp.abstrak.domain.stats.repository.ListeningSessionStore
import org.evoionosp.abstrak.domain.stats.repository.ListeningStatsRepository
import org.evoionosp.abstrak.domain.stats.sync.ListeningSyncScheduler
import org.evoionosp.abstrak.domain.stats.usecase.RefreshListeningStatsUseCase
import org.evoionosp.abstrak.domain.time.WallClock

class FakeListeningStatsRepository(
    history: ListeningHistory? = null,
) : ListeningStatsRepository {
    val history = MutableStateFlow(history)
    var refreshResult: DomainResult<Unit> = DomainResult.Success(Unit)

    /** The access token each refresh asked with, in order. */
    val refreshes = mutableListOf<String>()

    /** Runs on each refresh, before it answers, so a test can have the server send its stats. */
    var onRefresh: suspend () -> Unit = {}

    override fun observeHistory(): Flow<ListeningHistory?> = history

    override suspend fun refreshHistory(
        baseUrl: String,
        accessToken: String,
    ): DomainResult<Unit> {
        refreshes += accessToken
        onRefresh()
        return refreshResult
    }

    var sendResult: DomainResult<Unit> = DomainResult.Success(Unit)

    /** Each batch of sessions sent, in order. */
    val sent = mutableListOf<List<ListeningSession>>()

    /** The store a batch leaves once it's sent, when a test has one. */
    var sessions: FakeListeningSessionStore? = null

    override suspend fun sendSessions(
        baseUrl: String,
        accessToken: String,
        sessions: List<ListeningSession>,
    ): DomainResult<Unit> {
        sent += sessions
        if (sendResult is DomainResult.Success) this.sessions?.remove(sessions)
        return sendResult
    }
}

class FakeListeningSessionStore : ListeningSessionStore {
    private val rows = linkedMapOf<String, ListeningSession>()

    override suspend fun put(session: ListeningSession) {
        rows[session.id] = session
    }

    override suspend fun getAll(): List<ListeningSession> = rows.values.sortedBy { it.startedAtMillis }

    fun remove(sessions: List<ListeningSession>) {
        sessions.forEach { rows.remove(it.id) }
    }
}

class FakeListeningSyncScheduler : ListeningSyncScheduler {
    var scheduled = 0
    var scheduledNow = 0
    var scheduledAfterPause = 0

    override fun schedule() {
        scheduled++
    }

    override fun scheduleNow() {
        scheduledNow++
    }

    override fun scheduleAfterPause() {
        scheduledAfterPause++
    }
}

/** A [RefreshListeningStatsUseCase] over [repository], for whoever [sessionStore] has signed in. */
fun testRefreshListeningStatsUseCase(
    sessionStore: SessionStore,
    repository: ListeningStatsRepository,
    clock: WallClock = WallClock { 0L },
): RefreshListeningStatsUseCase {
    val auth = FakeAuthRepository(LoginResult.Success(LoginData("new-access", "refresh-2", "user-1")))
    return RefreshListeningStatsUseCase(
        getValidSession = GetValidSessionUseCase(sessionStore, SessionRefreshCoordinator(sessionStore, auth)),
        repository = repository,
        clock = clock,
    )
}

/** Listening of [minutesByDay], with its totals added up from them. */
fun testListeningHistory(
    vararg minutesByDay: Pair<LocalDate, Long>,
    itemsFinished: Int = 0,
    readAtMillis: Long = 0L,
): ListeningHistory =
    ListeningHistory(
        itemsFinished = itemsFinished,
        daysListened = minutesByDay.size,
        totalSeconds = minutesByDay.sumOf { it.second } * 60,
        secondsByDay = minutesByDay.associate { (day, minutes) -> day to minutes * 60 },
        readAtMillis = readAtMillis,
    )

fun testListeningSession(
    id: String = "session-1",
    audiobookId: String = "book-1",
    date: LocalDate = LocalDate.of(2026, 12, 29),
    startedAtMillis: Long = 1L,
    updatedAtMillis: Long = startedAtMillis,
    listenedMillis: Long = 60_000L,
): ListeningSession =
    ListeningSession(
        id = id,
        libraryId = "lib-1",
        audiobookId = audiobookId,
        date = date,
        startedAtMillis = startedAtMillis,
        updatedAtMillis = updatedAtMillis,
        startSeconds = 0.0,
        currentSeconds = 60.0,
        listenedMillis = listenedMillis,
    )
