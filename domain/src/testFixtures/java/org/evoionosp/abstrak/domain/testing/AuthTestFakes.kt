package org.evoionosp.abstrak.domain.testing
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import org.evoionosp.abstrak.domain.audiobook.repository.LastBookStore
import org.evoionosp.abstrak.domain.audiobook.repository.PendingProgressStore
import org.evoionosp.abstrak.domain.audiobook.sync.ProgressSyncScheduler
import org.evoionosp.abstrak.domain.audiobook.usecase.SchedulePendingProgressSyncUseCase
import org.evoionosp.abstrak.domain.auth.SessionRefreshCoordinator
import org.evoionosp.abstrak.domain.auth.model.LoginData
import org.evoionosp.abstrak.domain.auth.model.LoginResult
import org.evoionosp.abstrak.domain.auth.repository.AuthRepository
import org.evoionosp.abstrak.domain.bookmark.repository.BookmarkRepository
import org.evoionosp.abstrak.domain.bookmark.sync.BookmarkSyncScheduler
import org.evoionosp.abstrak.domain.bookmark.usecase.SchedulePendingBookmarkSyncUseCase
import org.evoionosp.abstrak.domain.session.AccountDataLock
import org.evoionosp.abstrak.domain.session.CoverArtCache
import org.evoionosp.abstrak.domain.session.DownloadStore
import org.evoionosp.abstrak.domain.session.LocalCatalogCleaner
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.SessionChangeLock
import org.evoionosp.abstrak.domain.session.SessionStore
import org.evoionosp.abstrak.domain.session.usecase.ClearAccountDataUseCase
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.session.usecase.SaveSessionUseCase
import org.evoionosp.abstrak.domain.stats.repository.ListeningSessionStore
import org.evoionosp.abstrak.domain.stats.sync.ListeningSyncScheduler
import org.evoionosp.abstrak.domain.stats.usecase.SchedulePendingListeningSyncUseCase

class FakeSessionStore(
    initialSession: LoginSession?,
    lastServerUrl: String? = initialSession?.baseUrl,
) : SessionStore {
    private val backing = MutableStateFlow(initialSession)
    private val lastServer = MutableStateFlow(lastServerUrl)
    override val session: Flow<LoginSession?> = backing
    override val lastServerUrl: Flow<String?> = lastServer

    /** Like the real store: the last account saved, kept through clearSession. */
    var owner: String? = initialSession?.accountKey

    override suspend fun saveSession(session: LoginSession): LoginSession {
        backing.value = session
        lastServer.value = session.baseUrl
        owner = session.accountKey
        return session
    }

    override suspend fun clearSession() {
        backing.value = null
    }

    override suspend fun replaceSessionIfCurrent(
        expected: LoginSession,
        session: LoginSession,
    ): Boolean {
        if (backing.value != expected) return false
        saveSession(session)
        return true
    }

    override suspend fun clearSessionIfCurrent(expected: LoginSession): Boolean {
        if (backing.value != expected) return false
        clearSession()
        return true
    }

    override suspend fun dataOwner(): String? = owner

    override suspend fun clearDataOwner() {
        owner = null
    }
}

class FakeAuthRepository(
    private val refreshResult: LoginResult,
) : AuthRepository {
    var refreshCallCount = 0
        private set

    override suspend fun login(
        baseUrl: String,
        username: String,
        password: String,
    ): LoginResult = refreshResult

    override suspend fun refreshSession(
        baseUrl: String,
        refreshToken: String,
    ): LoginResult {
        refreshCallCount++
        return refreshResult
    }
}

/** The session of whoever [sessionStore] has signed in. */
fun testGetValidSessionUseCase(sessionStore: SessionStore): GetValidSessionUseCase {
    val auth = FakeAuthRepository(LoginResult.Success(LoginData("new-access", "refresh-2", "user-1")))
    return GetValidSessionUseCase(sessionStore, SessionRefreshCoordinator(sessionStore, auth))
}

/** A [SaveSessionUseCase] over fakes: removing an account's data runs [catalogCleaner] (succeeding by default). */
fun testSaveSessionUseCase(
    sessionStore: SessionStore,
    catalogCleaner: LocalCatalogCleaner = LocalCatalogCleaner { },
    pendingProgressStore: PendingProgressStore = FakePendingProgressStore(),
    progressSyncScheduler: ProgressSyncScheduler = FakeProgressSyncScheduler(),
    bookmarkRepository: BookmarkRepository = FakeBookmarkRepository(),
    bookmarkSyncScheduler: BookmarkSyncScheduler = FakeBookmarkSyncScheduler(),
    listeningSessionStore: ListeningSessionStore = FakeListeningSessionStore(),
    listeningSyncScheduler: ListeningSyncScheduler = FakeListeningSyncScheduler(),
    lastBookStore: LastBookStore = FakeLastBookStore(),
    sessionChangeLock: SessionChangeLock = SessionChangeLock(),
    accountDataLock: AccountDataLock = AccountDataLock(),
): SaveSessionUseCase =
    SaveSessionUseCase(
        sessionStore = sessionStore,
        sessionChangeLock = sessionChangeLock,
        accountDataLock = accountDataLock,
        clearAccountData =
            ClearAccountDataUseCase(
                DownloadStore { },
                CoverArtCache { },
                catalogCleaner,
                accountDataLock,
                lastBookStore,
            ),
        schedulePendingProgressSync =
            SchedulePendingProgressSyncUseCase(
                pendingProgressStore,
                progressSyncScheduler,
            ),
        schedulePendingBookmarkSync = SchedulePendingBookmarkSyncUseCase(bookmarkRepository, bookmarkSyncScheduler),
        schedulePendingListeningSync =
            SchedulePendingListeningSyncUseCase(listeningSessionStore, listeningSyncScheduler),
    )
