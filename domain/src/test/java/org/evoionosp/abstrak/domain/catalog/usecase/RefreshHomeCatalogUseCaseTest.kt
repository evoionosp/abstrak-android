package org.evoionosp.abstrak.domain.catalog.usecase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.audiobook.repository.AudiobookRepository
import org.evoionosp.abstrak.domain.audiobook.repository.ProgressRepository
import org.evoionosp.abstrak.domain.auth.SessionRefreshCoordinator
import org.evoionosp.abstrak.domain.auth.model.AuthError
import org.evoionosp.abstrak.domain.auth.model.LoginData
import org.evoionosp.abstrak.domain.auth.model.LoginResult
import org.evoionosp.abstrak.domain.catalog.CatalogRefreshTracker
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.library.model.LibraryListRefresh
import org.evoionosp.abstrak.domain.library.model.SyncStatus
import org.evoionosp.abstrak.domain.library.repository.LibraryRepository
import org.evoionosp.abstrak.domain.library.sync.LibrarySyncPolicy
import org.evoionosp.abstrak.domain.library.usecase.SyncLibraryBooksUseCase
import org.evoionosp.abstrak.domain.server.AskedByUser
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.testing.FakeAudiobookRepository
import org.evoionosp.abstrak.domain.testing.FakeAuthRepository
import org.evoionosp.abstrak.domain.testing.FakeLibraryRepository
import org.evoionosp.abstrak.domain.testing.FakeServerReachability
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.domain.testing.testLibrary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RefreshHomeCatalogUseCaseTest {
    private val session =
        LoginSession(
            accessToken = "access-1",
            refreshToken = "refresh-1",
            userId = "user-1",
            username = "demo",
            baseUrl = "https://example.com",
        )

    @Test
    fun `returns SessionExpired when there is no session`() =
        runTest {
            val graph = graph(session = null)
            assertEquals(RefreshHomeCatalogResult.SessionExpired, graph.useCase(force = true))
            assertEquals(0, graph.libraries.refreshCallCount)
        }

    @Test
    fun `refreshes the selected library end to end`() =
        runTest {
            val graph =
                graph(
                    libraries = listOf(testLibrary(isSelected = true), testLibrary(id = "lib-2")),
                    selected = testLibrary(isSelected = true),
                )
            assertEquals(RefreshHomeCatalogResult.Success, graph.useCase(force = true))
            assertEquals(listOf("lib-1"), graph.audiobooks.refreshedBookLibraries)
            assertEquals(1, graph.audiobooks.progressRefreshes)
        }

    @Test
    fun `falls back to the first library when nothing is selected`() =
        runTest {
            val graph =
                graph(
                    libraries = listOf(testLibrary(id = "lib-1"), testLibrary(id = "lib-2")),
                    selected = null,
                )
            assertEquals(RefreshHomeCatalogResult.Success, graph.useCase(force = true))
            assertEquals(listOf("lib-1"), graph.audiobooks.refreshedBookLibraries)
        }

    @Test
    fun `reports SessionExpired when the library refresh is refused and the server ended the session`() =
        runTest {
            val graph =
                graph(
                    libraries = listOf(testLibrary(isSelected = true)),
                    selected = testLibrary(isSelected = true),
                    libraryRefresh = DomainResult.Failure(CatalogError.AUTH),
                    serverEndsSession = true,
                )
            assertEquals(RefreshHomeCatalogResult.SessionExpired, graph.useCase(force = true))
        }

    @Test
    fun `a refusal from the library refresh with the session still signed in is a failure, not a sign-out`() =
        runTest {
            val graph =
                graph(
                    libraries = listOf(testLibrary(isSelected = true)),
                    selected = testLibrary(isSelected = true),
                    libraryRefresh = DomainResult.Failure(CatalogError.AUTH),
                )
            assertTrue(graph.useCase(force = true) != RefreshHomeCatalogResult.SessionExpired)
        }

    @Test
    fun `a session the server ends as its token is renewed expires the refresh before it asks for anything`() =
        runTest {
            val expired = session.copy(accessTokenExpiresAtEpochSeconds = 1L)
            val graph = graph(session = expired, renewal = LoginResult.Failure(AuthError.HTTP, 401))
            assertEquals(RefreshHomeCatalogResult.SessionExpired, graph.useCase(force = true))
            assertEquals(0, graph.libraries.refreshCallCount)
        }

    @Test
    fun `a token that can't be renewed for now leaves the refresh to go on with the session it has`() =
        runTest {
            val expired = session.copy(accessTokenExpiresAtEpochSeconds = 1L)
            val library = testLibrary(isSelected = true)
            for (reason in listOf(LoginResult.Failure(AuthError.HTTP, 503), LoginResult.Failure(AuthError.SERVER_UNREACHABLE))) {
                val graph = graph(session = expired, libraries = listOf(library), selected = library, renewal = reason)
                assertEquals(RefreshHomeCatalogResult.Success, graph.useCase(force = false))
                assertEquals(listOf(library.id), graph.audiobooks.refreshedBookLibraries)
            }
        }

    @Test
    fun `reports SessionExpired when the audiobook refresh is refused and the server ended the session`() =
        runTest {
            val graph =
                graph(
                    libraries = listOf(testLibrary(isSelected = true)),
                    selected = testLibrary(isSelected = true),
                    booksRefresh = DomainResult.Failure(CatalogError.AUTH),
                    serverEndsSession = true,
                )
            assertEquals(RefreshHomeCatalogResult.SessionExpired, graph.useCase(force = true))
        }

    @Test
    fun `a refusal from the audiobook refresh with the session still signed in is a failure, not a sign-out`() =
        runTest {
            val graph =
                graph(
                    libraries = listOf(testLibrary(isSelected = true)),
                    selected = testLibrary(isSelected = true),
                    booksRefresh = DomainResult.Failure(CatalogError.AUTH),
                )
            assertTrue(graph.useCase(force = true) != RefreshHomeCatalogResult.SessionExpired)
        }

    @Test
    fun `reports SessionExpired when the progress read is refused and the server ended the session`() =
        runTest {
            val graph =
                graph(
                    libraries = listOf(testLibrary(isSelected = true)),
                    selected = testLibrary(isSelected = true),
                    progressRefresh = DomainResult.Failure(CatalogError.AUTH),
                    serverEndsSession = true,
                )
            assertEquals(RefreshHomeCatalogResult.SessionExpired, graph.useCase(force = true))
        }

    @Test
    fun `a refused progress read with the session still signed in is a failure, not a sign-out`() =
        runTest {
            val graph =
                graph(
                    libraries = listOf(testLibrary(isSelected = true)),
                    selected = testLibrary(isSelected = true),
                    progressRefresh = DomainResult.Failure(CatalogError.AUTH),
                )
            assertEquals(RefreshHomeCatalogResult.Failure(CatalogError.AUTH), graph.useCase(force = true))
        }

    @Test
    fun `a superseded library list starts no book sync and leaves the last refresh result alone`() =
        runTest {
            val selected = testLibrary(isSelected = true)
            val graph = graph(libraries = listOf(selected), selected = selected)
            assertEquals(RefreshHomeCatalogResult.Success, graph.useCase(force = true))
            graph.libraries.refreshResult = DomainResult.Success(LibraryListRefresh.Superseded)
            assertEquals(RefreshHomeCatalogResult.Superseded, graph.useCase(force = true))
            assertEquals(listOf(selected.id), graph.audiobooks.refreshedBookLibraries)
            assertEquals(
                RefreshHomeCatalogResult.Success,
                graph.tracker.refreshes.value
                    .lastFor(session.signInKey),
            )
        }

    @Test
    fun `reports NO_AUDIOBOOK_LIBRARIES when the cache is empty`() =
        runTest {
            val graph = graph(libraries = emptyList(), selected = null)
            assertEquals(
                RefreshHomeCatalogResult.Failure(CatalogError.NO_AUDIOBOOK_LIBRARIES),
                graph.useCase(force = true),
            )
        }

    @Test
    fun `surfaces a non-auth library failure`() =
        runTest {
            val graph =
                graph(
                    libraries = listOf(testLibrary(isSelected = true)),
                    selected = testLibrary(isSelected = true),
                    libraryRefresh = DomainResult.Failure(CatalogError.NETWORK),
                )
            assertEquals(
                RefreshHomeCatalogResult.Failure(CatalogError.NETWORK),
                graph.useCase(force = true),
            )
        }

    @Test
    fun `surfaces a non-auth audiobook failure`() =
        runTest {
            val graph =
                graph(
                    libraries = listOf(testLibrary(isSelected = true)),
                    selected = testLibrary(isSelected = true),
                    booksRefresh = DomainResult.Failure(CatalogError.NOT_FOUND),
                )
            assertEquals(
                RefreshHomeCatalogResult.Failure(CatalogError.NOT_FOUND),
                graph.useCase(force = true),
            )
        }

    @Test
    fun `tolerates a progress read failing for a reason other than auth`() =
        runTest {
            val graph =
                graph(
                    libraries = listOf(testLibrary(isSelected = true)),
                    selected = testLibrary(isSelected = true),
                    progressRefresh = DomainResult.Failure(CatalogError.NETWORK),
                )
            assertEquals(RefreshHomeCatalogResult.Success, graph.useCase(force = true))
        }

    @Test
    fun `an automatic refresh skips a library that synced within the day but refreshes every book's progress`() =
        runTest {
            val graph =
                graph(
                    libraries = listOf(testLibrary(isSelected = true)),
                    selected = testLibrary(isSelected = true),
                    syncStatus = SyncStatus.Success(lastSyncedAtMillis = NOW - LibrarySyncPolicy.INTERVAL_MILLIS + 1),
                )
            assertEquals(RefreshHomeCatalogResult.Success, graph.useCase(force = false))
            assertEquals(0, graph.libraries.refreshCallCount)
            assertEquals(emptyList<String>(), graph.audiobooks.refreshedBookLibraries)
            assertEquals(1, graph.audiobooks.progressRefreshes)
        }

    @Test
    fun `an automatic refresh syncs a library whose last sync is a day old`() =
        runTest {
            val graph =
                graph(
                    libraries = listOf(testLibrary(isSelected = true)),
                    selected = testLibrary(isSelected = true),
                    syncStatus = SyncStatus.Stale(NOW - LibrarySyncPolicy.INTERVAL_MILLIS, CatalogError.NETWORK),
                )
            assertEquals(RefreshHomeCatalogResult.Success, graph.useCase(force = false))
            assertEquals(1, graph.libraries.refreshCallCount)
            assertEquals(listOf("lib-1"), graph.audiobooks.refreshedBookLibraries)
        }

    @Test
    fun `an automatic refresh syncs a library that never synced`() =
        runTest {
            val graph =
                graph(
                    libraries = listOf(testLibrary(isSelected = true)),
                    selected = testLibrary(isSelected = true),
                    syncStatus = SyncStatus.Idle,
                )
            assertEquals(RefreshHomeCatalogResult.Success, graph.useCase(force = false))
            assertEquals(1, graph.libraries.refreshCallCount)
            assertEquals(listOf("lib-1"), graph.audiobooks.refreshedBookLibraries)
        }

    @Test
    fun `an automatic refresh fetches the library list when none is on the device`() =
        runTest {
            val graph = graph(libraries = emptyList(), selected = null)
            graph.useCase(force = false)
            assertEquals(1, graph.libraries.refreshCallCount)
        }

    @Test
    fun `a forced refresh syncs a library that synced moments ago`() =
        runTest {
            val graph =
                graph(
                    libraries = listOf(testLibrary(isSelected = true)),
                    selected = testLibrary(isSelected = true),
                    syncStatus = SyncStatus.Success(lastSyncedAtMillis = NOW),
                )
            assertEquals(RefreshHomeCatalogResult.Success, graph.useCase(force = true))
            assertEquals(1, graph.libraries.refreshCallCount)
            assertEquals(listOf("lib-1"), graph.audiobooks.refreshedBookLibraries)
        }

    @Test
    fun `a pull to refresh during an automatic refresh asks for the library's books once`() =
        runTest {
            val graph = graph(libraries = listOf(testLibrary(isSelected = true)), selected = testLibrary(isSelected = true))
            val release = graph.holdBooks()
            val automatic = async { graph.useCase(force = false) }
            runCurrent()
            val pull = async { graph.useCase(force = true) }
            runCurrent()
            release.complete(Unit)
            assertEquals(RefreshHomeCatalogResult.Success, automatic.await())
            assertEquals(RefreshHomeCatalogResult.Success, pull.await())
            assertEquals(listOf("lib-1"), graph.audiobooks.refreshedBookLibraries)
        }

    @Test
    fun `refreshes asked for together make one, its result for each`() =
        runTest {
            val graph = graph(libraries = listOf(testLibrary(isSelected = true)), selected = testLibrary(isSelected = true))
            val release = graph.holdBooks()
            val refreshes = List(3) { async { graph.useCase(force = false) } }
            runCurrent()
            release.complete(Unit)
            refreshes.forEach { assertEquals(RefreshHomeCatalogResult.Success, it.await()) }
            assertEquals(1, graph.libraries.refreshCallCount)
            assertEquals(listOf("lib-1"), graph.audiobooks.refreshedBookLibraries)
            assertEquals(1, graph.audiobooks.progressRefreshes)
        }

    @Test
    fun `every book's progress is read alongside the library's books, not after them`() =
        runTest {
            val graph = graph(libraries = listOf(testLibrary(isSelected = true)), selected = testLibrary(isSelected = true))
            val release = graph.holdBooks()
            val refresh = async { graph.useCase(force = true) }
            runCurrent()
            assertEquals(listOf("lib-1"), graph.audiobooks.refreshedBookLibraries)
            assertEquals(1, graph.audiobooks.progressRefreshes)
            release.complete(Unit)
            assertEquals(RefreshHomeCatalogResult.Success, refresh.await())
        }

    @Test
    fun `a pull to refresh is what the user asked for, every request of it, and an automatic refresh isn't`() =
        runTest {
            for (force in listOf(true, false)) {
                val graph = graph(libraries = listOf(testLibrary(isSelected = true)), selected = testLibrary(isSelected = true))
                val asked = mutableMapOf<String, Boolean>()
                graph.libraries.onRefresh = { asked["libraries"] = AskedByUser.isCurrent() }
                graph.audiobooks.onRefreshBooks = { asked["books"] = AskedByUser.isCurrent() }
                graph.audiobooks.onRefreshProgress = { asked["progress"] = AskedByUser.isCurrent() }
                assertEquals(RefreshHomeCatalogResult.Success, graph.useCase(force = force))
                assertEquals(mapOf("libraries" to force, "books" to force, "progress" to force), asked)
            }
        }

    @Test
    fun `a refresh whose library list can't reach the server stops there, out of reach or not`() =
        runTest {
            val reachability = FakeServerReachability(unreachable = true)
            val graph =
                graph(
                    libraries = listOf(testLibrary(isSelected = true)),
                    selected = testLibrary(isSelected = true),
                    libraryRefresh = DomainResult.Failure(CatalogError.NETWORK),
                    reachability = reachability,
                )
            assertEquals(RefreshHomeCatalogResult.Failure(CatalogError.NETWORK), graph.useCase(force = true))
            reachability.unreachable = false
            assertEquals(RefreshHomeCatalogResult.Failure(CatalogError.NETWORK), graph.useCase(force = true))
            assertEquals(emptyList<String>(), graph.audiobooks.refreshedBookLibraries)
        }

    @Test
    fun `with the server out of reach, a library list that failed otherwise stops the refresh too`() =
        runTest {
            val reachability = FakeServerReachability(unreachable = true)
            val graph =
                graph(
                    libraries = listOf(testLibrary(isSelected = true)),
                    selected = testLibrary(isSelected = true),
                    libraryRefresh = DomainResult.Failure(CatalogError.UNKNOWN),
                    reachability = reachability,
                )
            assertEquals(RefreshHomeCatalogResult.Failure(CatalogError.UNKNOWN), graph.useCase(force = true))
            assertEquals(emptyList<String>(), graph.audiobooks.refreshedBookLibraries)
            // the server answering, a list it turned down doesn't hold the books back
            reachability.unreachable = false
            assertEquals(RefreshHomeCatalogResult.Failure(CatalogError.UNKNOWN), graph.useCase(force = true))
            assertEquals(listOf("lib-1"), graph.audiobooks.refreshedBookLibraries)
        }

    /** Holds the library's books on their way until the returned signal. */
    private fun Graph.holdBooks(): CompletableDeferred<Unit> {
        val release = CompletableDeferred<Unit>()
        audiobooks.onRefreshBooks = { release.await() }
        return release
    }

    private fun graph(
        session: LoginSession? = this.session,
        libraries: List<org.evoionosp.abstrak.domain.library.model.AudiobookLibrary> = emptyList(),
        selected: org.evoionosp.abstrak.domain.library.model.AudiobookLibrary? = null,
        libraryRefresh: DomainResult<LibraryListRefresh> = DomainResult.Success(LibraryListRefresh.Ready),
        booksRefresh: DomainResult<Unit> = DomainResult.Success(Unit),
        progressRefresh: DomainResult<Unit> = DomainResult.Success(Unit),
        syncStatus: SyncStatus = SyncStatus.Idle,
        serverEndsSession: Boolean = false,
        reachability: FakeServerReachability = FakeServerReachability(),
        renewal: LoginResult = LoginResult.Success(LoginData("new-access", "refresh-2", "user-1")),
    ): Graph {
        val store = FakeSessionStore(session)
        val auth = FakeAuthRepository(renewal)
        val libraryRepository =
            FakeLibraryRepository(
                libraries = libraries,
                selectedLibrary = selected,
                refreshResult = libraryRefresh,
            )
        val audiobookRepository =
            FakeAudiobookRepository(
                refreshBooksResult = booksRefresh,
                refreshProgressResult = progressRefresh,
            ).also { it.syncStatus = syncStatus }

        // As a turned-down token refresh does: the refused request comes back after the session is gone.
        suspend fun <T> DomainResult<T>.endingSession(): DomainResult<T> =
            also { if (serverEndsSession && it is DomainResult.Failure && it.error == CatalogError.AUTH) store.clearSession() }
        val libraries =
            object : LibraryRepository by libraryRepository {
                override suspend fun refreshLibraries(
                    baseUrl: String,
                    accessToken: String,
                ) = libraryRepository.refreshLibraries(baseUrl, accessToken).endingSession()
            }
        val audiobooks =
            object : AudiobookRepository by audiobookRepository {
                override suspend fun refreshAudiobooks(
                    baseUrl: String,
                    accessToken: String,
                    libraryId: String,
                ) = audiobookRepository.refreshAudiobooks(baseUrl, accessToken, libraryId).endingSession()
            }
        val progress =
            object : ProgressRepository by audiobookRepository {
                override suspend fun refreshProgress(
                    baseUrl: String,
                    accessToken: String,
                ) = audiobookRepository.refreshProgress(baseUrl, accessToken).endingSession()
            }
        val tracker = CatalogRefreshTracker()
        val useCase =
            RefreshHomeCatalogUseCase(
                getValidSessionUseCase = GetValidSessionUseCase(store, SessionRefreshCoordinator(store, auth)),
                libraryRepository = libraries,
                syncLibraryBooksUseCase = SyncLibraryBooksUseCase(audiobooks) { NOW },
                progressRepository = progress,
                refreshTracker = tracker,
                serverReachability = reachability,
            )
        return Graph(useCase, libraryRepository, audiobookRepository, tracker)
    }

    private companion object {
        const val NOW = 1_700_000_000_000L
    }

    private data class Graph(
        val useCase: RefreshHomeCatalogUseCase,
        val libraries: FakeLibraryRepository,
        val audiobooks: FakeAudiobookRepository,
        val tracker: CatalogRefreshTracker,
    )
}
