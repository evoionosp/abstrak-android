package org.evoionosp.abstrak.domain.catalog.usecase
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.audiobook.repository.AudiobookRepository
import org.evoionosp.abstrak.domain.audiobook.usecase.RefreshContinueListeningUseCase
import org.evoionosp.abstrak.domain.auth.SessionRefreshCoordinator
import org.evoionosp.abstrak.domain.auth.model.LoginData
import org.evoionosp.abstrak.domain.auth.model.LoginResult
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.library.model.SyncStatus
import org.evoionosp.abstrak.domain.library.repository.LibraryRepository
import org.evoionosp.abstrak.domain.library.sync.LibrarySyncPolicy
import org.evoionosp.abstrak.domain.library.usecase.ObserveLibrariesUseCase
import org.evoionosp.abstrak.domain.library.usecase.ObserveSelectedLibraryUseCase
import org.evoionosp.abstrak.domain.library.usecase.RefreshLibrariesUseCase
import org.evoionosp.abstrak.domain.library.usecase.SyncLibraryBooksUseCase
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.testing.FakeAudiobookRepository
import org.evoionosp.abstrak.domain.testing.FakeAuthRepository
import org.evoionosp.abstrak.domain.testing.FakeLibraryRepository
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
            assertEquals(listOf("lib-1"), graph.audiobooks.refreshedContinueLibraries)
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
    fun `reports SessionExpired when continue listening is refused and the server ended the session`() =
        runTest {
            val graph =
                graph(
                    libraries = listOf(testLibrary(isSelected = true)),
                    selected = testLibrary(isSelected = true),
                    continueRefresh = DomainResult.Failure(CatalogError.AUTH),
                    serverEndsSession = true,
                )
            assertEquals(RefreshHomeCatalogResult.SessionExpired, graph.useCase(force = true))
        }

    @Test
    fun `a refusal from continue listening with the session still signed in is a failure, not a sign-out`() =
        runTest {
            val graph =
                graph(
                    libraries = listOf(testLibrary(isSelected = true)),
                    selected = testLibrary(isSelected = true),
                    continueRefresh = DomainResult.Failure(CatalogError.AUTH),
                )
            assertTrue(graph.useCase(force = true) != RefreshHomeCatalogResult.SessionExpired)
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
    fun `tolerates a non-auth continue listening failure`() =
        runTest {
            val graph =
                graph(
                    libraries = listOf(testLibrary(isSelected = true)),
                    selected = testLibrary(isSelected = true),
                    continueRefresh = DomainResult.Failure(CatalogError.NETWORK),
                )
            assertEquals(RefreshHomeCatalogResult.Success, graph.useCase(force = true))
        }

    @Test
    fun `an automatic refresh skips a library that synced within the day but refreshes continue listening`() =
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
            assertEquals(listOf("lib-1"), graph.audiobooks.refreshedContinueLibraries)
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

    private fun graph(
        session: LoginSession? = this.session,
        libraries: List<org.evoionosp.abstrak.domain.library.model.AudiobookLibrary> = emptyList(),
        selected: org.evoionosp.abstrak.domain.library.model.AudiobookLibrary? = null,
        libraryRefresh: DomainResult<Unit> = DomainResult.Success(Unit),
        booksRefresh: DomainResult<Unit> = DomainResult.Success(Unit),
        continueRefresh: DomainResult<Unit> = DomainResult.Success(Unit),
        syncStatus: SyncStatus = SyncStatus.Idle,
        serverEndsSession: Boolean = false,
    ): Graph {
        val store = FakeSessionStore(session)
        val auth = FakeAuthRepository(LoginResult.Success(LoginData("new-access", "refresh-2", "user-1")))
        val libraryRepository =
            FakeLibraryRepository(
                libraries = libraries,
                selectedLibrary = selected,
                refreshResult = libraryRefresh,
            )
        val audiobookRepository =
            FakeAudiobookRepository(
                refreshBooksResult = booksRefresh,
                refreshContinueResult = continueRefresh,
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

                override suspend fun refreshContinueListening(
                    baseUrl: String,
                    accessToken: String,
                    libraryId: String,
                ) = audiobookRepository.refreshContinueListening(baseUrl, accessToken, libraryId).endingSession()
            }
        val useCase =
            RefreshHomeCatalogUseCase(
                getValidSessionUseCase = GetValidSessionUseCase(store, SessionRefreshCoordinator(store, auth)),
                refreshLibrariesUseCase = RefreshLibrariesUseCase(libraries),
                observeSelectedLibraryUseCase = ObserveSelectedLibraryUseCase(libraryRepository),
                observeLibrariesUseCase = ObserveLibrariesUseCase(libraryRepository),
                syncLibraryBooksUseCase = SyncLibraryBooksUseCase(audiobooks) { NOW },
                refreshContinueListeningUseCase = RefreshContinueListeningUseCase(audiobooks),
            )
        return Graph(useCase, libraryRepository, audiobookRepository)
    }

    private companion object {
        const val NOW = 1_700_000_000_000L
    }

    private data class Graph(
        val useCase: RefreshHomeCatalogUseCase,
        val libraries: FakeLibraryRepository,
        val audiobooks: FakeAudiobookRepository,
    )
}
