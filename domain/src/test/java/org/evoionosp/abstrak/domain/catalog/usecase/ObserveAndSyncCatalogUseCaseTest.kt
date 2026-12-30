package org.evoionosp.abstrak.domain.catalog.usecase
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.audiobook.usecase.RefreshProgressUseCase
import org.evoionosp.abstrak.domain.auth.SessionRefreshCoordinator
import org.evoionosp.abstrak.domain.auth.model.LoginData
import org.evoionosp.abstrak.domain.auth.model.LoginResult
import org.evoionosp.abstrak.domain.catalog.CatalogRefreshTracker
import org.evoionosp.abstrak.domain.library.model.SyncStatus
import org.evoionosp.abstrak.domain.library.usecase.ObserveLibrariesUseCase
import org.evoionosp.abstrak.domain.library.usecase.ObserveSelectedLibraryUseCase
import org.evoionosp.abstrak.domain.library.usecase.RefreshLibrariesUseCase
import org.evoionosp.abstrak.domain.library.usecase.SyncLibraryBooksUseCase
import org.evoionosp.abstrak.domain.server.ServerReachability
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.testing.FakeAudiobookRepository
import org.evoionosp.abstrak.domain.testing.FakeAuthRepository
import org.evoionosp.abstrak.domain.testing.FakeConnectivityObserver
import org.evoionosp.abstrak.domain.testing.FakeLibraryRepository
import org.evoionosp.abstrak.domain.testing.FakeListeningStatsRepository
import org.evoionosp.abstrak.domain.testing.FakeLocalNetworkAccess
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.domain.testing.testLibrary
import org.evoionosp.abstrak.domain.testing.testRefreshListeningStatsUseCase
import org.junit.Assert.assertEquals
import org.junit.Test

class ObserveAndSyncCatalogUseCaseTest {
    private val session =
        LoginSession(
            accessToken = "access-1",
            refreshToken = "refresh-1",
            userId = "user-1",
            username = "demo",
            baseUrl = "https://example.com",
        )

    @Test
    fun `does nothing while offline`() =
        runTest {
            val graph = graph()
            backgroundScope.launch(collectImmediately()) { graph.useCase().collect {} }
            advanceUntilIdle()
            assertEquals(0, graph.libraries.refreshCallCount)
            assertEquals(emptyList<String>(), graph.audiobooks.refreshedBookLibraries)
            assertEquals(0, graph.audiobooks.progressRefreshes)
        }

    @Test
    fun `starting online syncs a due library once`() =
        runTest {
            val graph = graph(initiallyConnected = true)
            backgroundScope.launch(collectImmediately()) { graph.useCase().collect {} }
            advanceUntilIdle()
            assertEquals(1, graph.libraries.refreshCallCount)
            assertEquals(listOf("lib-1"), graph.audiobooks.refreshedBookLibraries)
            assertEquals(1, graph.audiobooks.progressRefreshes)
        }

    @Test
    fun `syncs a due library when connectivity is restored`() =
        runTest {
            val graph = graph()
            backgroundScope.launch(collectImmediately()) { graph.useCase().collect {} }
            advanceUntilIdle()
            graph.connectivity.setConnected(true)
            advanceUntilIdle()
            assertEquals(1, graph.libraries.refreshCallCount)
            assertEquals(listOf("lib-1"), graph.audiobooks.refreshedBookLibraries)
            assertEquals(1, graph.audiobooks.progressRefreshes)
        }

    @Test
    fun `coming online leaves a library synced within the day alone but refreshes every book's progress`() =
        runTest {
            val graph = graph(syncStatus = SyncStatus.Success(lastSyncedAtMillis = NOW - 60_000))
            backgroundScope.launch(collectImmediately()) { graph.useCase().collect {} }
            graph.connectivity.setConnected(true)
            advanceUntilIdle()
            assertEquals(0, graph.libraries.refreshCallCount)
            assertEquals(emptyList<String>(), graph.audiobooks.refreshedBookLibraries)
            assertEquals(1, graph.audiobooks.progressRefreshes)
        }

    @Test
    fun `switching library does not sync from here`() =
        runTest {
            val graph = graph(syncStatus = SyncStatus.Success(lastSyncedAtMillis = NOW))
            backgroundScope.launch(collectImmediately()) { graph.useCase().collect {} }
            graph.connectivity.setConnected(true)
            advanceUntilIdle()
            graph.libraries.selectLibrary("lib-2")
            advanceUntilIdle()
            assertEquals(emptyList<String>(), graph.audiobooks.refreshedBookLibraries)
            assertEquals(1, graph.audiobooks.progressRefreshes)
        }

    @Test
    fun `a sign-in while online syncs at once, without waiting for the network to change`() =
        runTest {
            val graph = graph(initiallyConnected = true, signedIn = null)
            backgroundScope.launch(collectImmediately()) { graph.useCase().collect {} }
            advanceUntilIdle()
            assertEquals(0, graph.libraries.refreshCallCount)
            graph.sessions.saveSession(session)
            advanceUntilIdle()
            assertEquals(1, graph.libraries.refreshCallCount)
            assertEquals(listOf("lib-1"), graph.audiobooks.refreshedBookLibraries)
        }

    @Test
    fun `a refreshed token is the same sign-in, and syncs nothing more`() =
        runTest {
            val graph = graph(initiallyConnected = true)
            backgroundScope.launch(collectImmediately()) { graph.useCase().collect {} }
            advanceUntilIdle()
            graph.sessions.saveSession(session.copy(accessToken = "access-2"))
            advanceUntilIdle()
            assertEquals(1, graph.libraries.refreshCallCount)
        }

    @Test
    fun `signing out syncs nothing, and the next sign-in does`() =
        runTest {
            val graph = graph(initiallyConnected = true)
            backgroundScope.launch(collectImmediately()) { graph.useCase().collect {} }
            advanceUntilIdle()
            graph.sessions.clearSession()
            advanceUntilIdle()
            assertEquals(1, graph.libraries.refreshCallCount)
            graph.sessions.saveSession(session.copy(signInId = "sign-in-2"))
            advanceUntilIdle()
            assertEquals(2, graph.libraries.refreshCallCount)
        }

    @Test
    fun `local network access granted refreshes what it held back, without the network changing`() =
        runTest {
            val localNetwork = FakeLocalNetworkAccess(granted = false)
            val graph = graph(initiallyConnected = true, localNetwork = localNetwork)
            backgroundScope.launch(collectImmediately()) { graph.useCase().collect {} }
            advanceUntilIdle()
            assertEquals(1, graph.audiobooks.progressRefreshes)
            localNetwork.permission = true
            localNetwork.recheck()
            advanceUntilIdle()
            assertEquals(2, graph.audiobooks.progressRefreshes)
            localNetwork.recheck()
            advanceUntilIdle()
            assertEquals(2, graph.audiobooks.progressRefreshes)
        }

    @Test
    fun `coming back to the app refreshes every book's progress, and leaves a library synced within the day alone`() =
        runTest {
            val comebacks = MutableSharedFlow<Unit>()
            val graph = graph(initiallyConnected = true, syncStatus = SyncStatus.Success(lastSyncedAtMillis = NOW - 60_000))
            backgroundScope.launch(collectImmediately()) { graph.useCase(comebacks).collect {} }
            advanceUntilIdle()
            assertEquals(1, graph.audiobooks.progressRefreshes)
            comebacks.emit(Unit)
            advanceUntilIdle()
            assertEquals(2, graph.audiobooks.progressRefreshes)
            comebacks.emit(Unit)
            advanceUntilIdle()
            assertEquals(3, graph.audiobooks.progressRefreshes)
            assertEquals(0, graph.libraries.refreshCallCount)
        }

    @Test
    fun `coming back to the app offline or signed out refreshes nothing`() =
        runTest {
            val comebacks = MutableSharedFlow<Unit>()
            val graph = graph(initiallyConnected = false)
            backgroundScope.launch(collectImmediately()) { graph.useCase(comebacks).collect {} }
            advanceUntilIdle()
            comebacks.emit(Unit)
            advanceUntilIdle()
            assertEquals(0, graph.audiobooks.progressRefreshes)
            graph.sessions.clearSession()
            graph.connectivity.setConnected(true)
            comebacks.emit(Unit)
            advanceUntilIdle()
            assertEquals(0, graph.audiobooks.progressRefreshes)
        }

    @Test
    fun `the listening stats are read after the catalog, and a slow answer doesn't hold up its next refresh`() =
        runTest {
            val graph = graph(initiallyConnected = true)
            val catalogReads = mutableListOf<Int>()
            graph.stats.onRefresh = {
                catalogReads += graph.audiobooks.progressRefreshes
                awaitCancellation()
            }
            backgroundScope.launch(collectImmediately()) { graph.useCase().collect {} }
            advanceUntilIdle()
            assertEquals(listOf(1), catalogReads)
            graph.connectivity.setConnected(false)
            graph.connectivity.setConnected(true)
            advanceUntilIdle()
            assertEquals(2, graph.audiobooks.progressRefreshes)
            assertEquals(listOf(1, 2), catalogReads)
        }

    private fun TestScope.collectImmediately() = UnconfinedTestDispatcher(testScheduler)

    private fun graph(
        initiallyConnected: Boolean = false,
        syncStatus: SyncStatus = SyncStatus.Idle,
        signedIn: LoginSession? = session,
        localNetwork: FakeLocalNetworkAccess = FakeLocalNetworkAccess(),
    ): Graph {
        val store = FakeSessionStore(signedIn)
        val auth = FakeAuthRepository(LoginResult.Success(LoginData("new-access", "refresh-2", "user-1")))
        val connectivity = FakeConnectivityObserver(initiallyConnected = initiallyConnected)
        val libraryRepository =
            FakeLibraryRepository(
                libraries =
                    listOf(
                        testLibrary(isSelected = true),
                        testLibrary(id = "lib-2", name = "Second"),
                    ),
                selectedLibrary = testLibrary(isSelected = true),
            )
        val audiobookRepository = FakeAudiobookRepository().also { it.syncStatus = syncStatus }
        val stats = FakeListeningStatsRepository()
        val refreshHomeCatalog =
            RefreshHomeCatalogUseCase(
                getValidSessionUseCase = GetValidSessionUseCase(store, SessionRefreshCoordinator(store, auth)),
                refreshLibrariesUseCase = RefreshLibrariesUseCase(libraryRepository),
                observeSelectedLibraryUseCase = ObserveSelectedLibraryUseCase(libraryRepository),
                observeLibrariesUseCase = ObserveLibrariesUseCase(libraryRepository),
                syncLibraryBooksUseCase = SyncLibraryBooksUseCase(audiobookRepository) { NOW },
                refreshProgressUseCase = RefreshProgressUseCase(audiobookRepository),
                refreshTracker = CatalogRefreshTracker(),
                serverReachability = ServerReachability { false },
            )
        val useCase =
            ObserveAndSyncCatalogUseCase(
                connectivityObserver = connectivity,
                sessionStore = store,
                refreshHomeCatalogUseCase = refreshHomeCatalog,
                refreshListeningStatsUseCase = testRefreshListeningStatsUseCase(store, stats),
                localNetworkAccess = localNetwork,
            )
        return Graph(useCase, connectivity, store, libraryRepository, audiobookRepository, stats)
    }

    private data class Graph(
        val useCase: ObserveAndSyncCatalogUseCase,
        val connectivity: FakeConnectivityObserver,
        val sessions: FakeSessionStore,
        val libraries: FakeLibraryRepository,
        val audiobooks: FakeAudiobookRepository,
        val stats: FakeListeningStatsRepository,
    )

    private companion object {
        const val NOW = 1_700_000_000_000L
    }
}
