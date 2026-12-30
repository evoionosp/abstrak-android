package org.evoionosp.abstrak.presentation.splash
import android.util.Log
import androidx.lifecycle.viewModelScope
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.evoionosp.abstrak.domain.audiobook.usecase.RefreshProgressUseCase
import org.evoionosp.abstrak.domain.auth.SessionRefreshCoordinator
import org.evoionosp.abstrak.domain.auth.model.LoginData
import org.evoionosp.abstrak.domain.auth.model.LoginResult
import org.evoionosp.abstrak.domain.auth.repository.AuthRepository
import org.evoionosp.abstrak.domain.bookmark.sync.PendingBookmarksFlusher
import org.evoionosp.abstrak.domain.catalog.CatalogRefreshTracker
import org.evoionosp.abstrak.domain.catalog.usecase.ObserveHomeShelvesUseCase
import org.evoionosp.abstrak.domain.catalog.usecase.RefreshHomeCatalogUseCase
import org.evoionosp.abstrak.domain.download.model.DownloadedBook
import org.evoionosp.abstrak.domain.download.repository.DownloadRepository
import org.evoionosp.abstrak.domain.download.usecase.ObserveDownloadedBooksUseCase
import org.evoionosp.abstrak.domain.library.model.AudiobookLibrary
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.library.model.LibraryListRefresh
import org.evoionosp.abstrak.domain.library.model.SyncStatus
import org.evoionosp.abstrak.domain.library.repository.LibraryRepository
import org.evoionosp.abstrak.domain.library.usecase.ObserveLibrariesUseCase
import org.evoionosp.abstrak.domain.library.usecase.ObserveSelectedLibraryUseCase
import org.evoionosp.abstrak.domain.library.usecase.RefreshLibrariesUseCase
import org.evoionosp.abstrak.domain.library.usecase.SyncLibraryBooksUseCase
import org.evoionosp.abstrak.domain.server.AskedByUser
import org.evoionosp.abstrak.domain.server.ServerReachability
import org.evoionosp.abstrak.domain.session.AccountDataLock
import org.evoionosp.abstrak.domain.session.CoverArtCache
import org.evoionosp.abstrak.domain.session.DownloadStore
import org.evoionosp.abstrak.domain.session.LocalCatalogCleaner
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.PlayerLogoutHandler
import org.evoionosp.abstrak.domain.session.SessionChangeLock
import org.evoionosp.abstrak.domain.session.usecase.ClearAccountDataUseCase
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.session.usecase.LogoutUserUseCase
import org.evoionosp.abstrak.domain.session.usecase.ObserveSessionUseCase
import org.evoionosp.abstrak.domain.settings.AppSettings
import org.evoionosp.abstrak.domain.stats.model.ListeningHistory
import org.evoionosp.abstrak.domain.stats.repository.ListeningStatsRepository
import org.evoionosp.abstrak.domain.stats.sync.PendingListeningFlusher
import org.evoionosp.abstrak.domain.testing.FakeAppSettingsStore
import org.evoionosp.abstrak.domain.testing.FakeAudiobookRepository
import org.evoionosp.abstrak.domain.testing.FakeConnectivityObserver
import org.evoionosp.abstrak.domain.testing.FakeDownloadRepository
import org.evoionosp.abstrak.domain.testing.FakeLastBookStore
import org.evoionosp.abstrak.domain.testing.FakeLibraryRepository
import org.evoionosp.abstrak.domain.testing.FakeListeningStatsRepository
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.domain.testing.testAudiobook
import org.evoionosp.abstrak.domain.time.WallClock
import org.evoionosp.abstrak.playback.LastBookRestore
import org.evoionosp.abstrak.playback.PlaybackConnection
import org.evoionosp.abstrak.playback.PlaybackState
import org.evoionosp.abstrak.presentation.testing.CapturingTree
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogAvailabilitySource
import org.evoionosp.abstrak.presentation.ui.catalog.HomeShelvesSnapshot
import org.evoionosp.abstrak.presentation.ui.download.DownloadedBooksSnapshot
import org.evoionosp.abstrak.presentation.ui.message.ShownErrors
import org.evoionosp.abstrak.presentation.ui.nowplaying.NowPlayingReadiness
import org.evoionosp.abstrak.presentation.ui.state.ScreenState
import org.evoionosp.abstrak.presentation.ui.stats.ListeningSnapshot
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import timber.log.Timber

@OptIn(ExperimentalCoroutinesApi::class)
class SplashViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val applicationScope = CoroutineScope(dispatcher)
    private val settings = FakeAppSettingsStore()
    private val connectivity = FakeConnectivityObserver(initiallyConnected = true)
    private val audiobooks = FakeAudiobookRepository()
    private var listening: ListeningStatsRepository = FakeListeningStatsRepository()
    private val tracker = CatalogRefreshTracker()
    private var downloads: DownloadRepository = FakeDownloadRepository()
    private val main = AudiobookLibrary(id = "lib-1", name = "Main", isSelected = true)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        applicationScope.cancel()
        Dispatchers.resetMain()
    }

    @Test
    fun `with no session, it signs out once the theme has loaded`() =
        runTest(dispatcher) {
            val viewModel = startup(FakeSessionStore(initialSession = null), cachedLibrary())
            advanceTimeBy(1_000)
            assertEquals(StartupState.Starting, viewModel.uiState.value.startup)
            viewModel.onThemeLoaded()
            runCurrent()
            assertEquals(StartupState.SignedOut, viewModel.uiState.value.startup)
        }

    @Test
    fun `a signed-in start opens Home as soon as the device's shelves and the theme are read`() =
        runTest(dispatcher) {
            audiobooks.setAudiobooks("lib-1", listOf(testAudiobook("dune")))
            audiobooks.setSyncStatus("lib-1", SyncStatus.Success(lastSyncedAtMillis = 1L))
            val session = session()
            val viewModel = startup(FakeSessionStore(session), cachedLibrary())
            viewModel.onThemeLoaded()
            advanceTimeBy(1)
            assertEquals(StartupState.Ready(session), viewModel.uiState.value.startup)
            assertTrue(snapshot.shelves.value?.content is ScreenState.Content)
        }

    @Test
    fun `the splash waits for the theme too, but no longer than its budget`() =
        runTest(dispatcher) {
            val session = session()
            val viewModel = startup(FakeSessionStore(session), cachedLibrary())
            advanceTimeBy(STARTUP_BUDGET_MILLIS - 1)
            assertEquals(StartupState.Starting, viewModel.uiState.value.startup)
            advanceTimeBy(2)
            assertEquals(StartupState.Ready(session), viewModel.uiState.value.startup)
        }

    @Test
    fun `the splash waits to know what can play offline, but no longer than its budget`() =
        runTest(dispatcher) {
            downloads = NeverAnsweringDownloads()
            val session = session()
            val viewModel = startup(FakeSessionStore(session), cachedLibrary())
            viewModel.onThemeLoaded()
            advanceTimeBy(STARTUP_BUDGET_MILLIS - 1)
            assertEquals(StartupState.Starting, viewModel.uiState.value.startup)
            advanceTimeBy(2)
            assertEquals(StartupState.Ready(session), viewModel.uiState.value.startup)
        }

    @Test
    fun `the splash waits for the listening on Home's card, none included, but no longer than its budget`() =
        runTest(dispatcher) {
            audiobooks.setAudiobooks("lib-1", listOf(testAudiobook("dune")))
            audiobooks.setSyncStatus("lib-1", SyncStatus.Success(lastSyncedAtMillis = 1L))
            val read = CompletableDeferred<Unit>()
            val device = listening
            listening =
                object : ListeningStatsRepository by device {
                    override fun observeHistory() = device.observeHistory().onStart { read.await() }
                }
            val session = session()
            val viewModel = startup(FakeSessionStore(session), cachedLibrary())
            viewModel.onThemeLoaded()
            advanceTimeBy(1_000)
            assertEquals(StartupState.Starting, viewModel.uiState.value.startup)
            read.complete(Unit)
            runCurrent()
            assertEquals(StartupState.Ready(session), viewModel.uiState.value.startup)
            listening =
                object : ListeningStatsRepository by device {
                    override fun observeHistory() = flow<ListeningHistory?> { awaitCancellation() }
                }
            val slow = startup(FakeSessionStore(session), cachedLibrary())
            slow.onThemeLoaded()
            advanceTimeBy(STARTUP_BUDGET_MILLIS - 1)
            assertEquals(StartupState.Starting, slow.uiState.value.startup)
            advanceTimeBy(2)
            assertEquals(StartupState.Ready(session), slow.uiState.value.startup)
        }

    @Test
    fun `a signed-in start waits for the last book to come back too, and opens Home as soon as it has`() =
        runTest(dispatcher) {
            audiobooks.setAudiobooks("lib-1", listOf(testAudiobook("dune")))
            audiobooks.setSyncStatus("lib-1", SyncStatus.Success(lastSyncedAtMillis = 1L))
            val restored = CompletableDeferred<Unit>()
            val session = session()
            val viewModel = startup(FakeSessionStore(session), cachedLibrary(), lastBook = LastBookRestore { restored.await() })
            viewModel.onThemeLoaded()
            advanceTimeBy(1_000)
            assertEquals(StartupState.Starting, viewModel.uiState.value.startup)
            restored.complete(Unit)
            runCurrent()
            assertEquals(StartupState.Ready(session), viewModel.uiState.value.startup)
        }

    @Test
    fun `a last book that never comes back holds the splash for its budget, no longer`() =
        runTest(dispatcher) {
            val session = session()
            val viewModel = startup(FakeSessionStore(session), cachedLibrary(), lastBook = LastBookRestore { awaitCancellation() })
            viewModel.onThemeLoaded()
            advanceTimeBy(STARTUP_BUDGET_MILLIS - 1)
            assertEquals(StartupState.Starting, viewModel.uiState.value.startup)
            advanceTimeBy(2)
            assertEquals(StartupState.Ready(session), viewModel.uiState.value.startup)
        }

    @Test
    fun `with the last book back, the splash waits for what the mini player draws of it, and opens Home once it's read`() =
        runTest(dispatcher) {
            audiobooks.setAudiobooks("lib-1", listOf(testAudiobook("dune")))
            audiobooks.setSyncStatus("lib-1", SyncStatus.Success(lastSyncedAtMillis = 1L))
            val session = session()
            val book = testAudiobook("dune").copy(coverUrl = "")
            val nowPlaying = nowPlaying(MutableStateFlow(PlaybackState(audiobook = book, isRestored = true)))
            val viewModel = startup(FakeSessionStore(session), cachedLibrary(), nowPlaying = nowPlaying)
            viewModel.onThemeLoaded()
            advanceTimeBy(1_000)
            assertEquals(StartupState.Starting, viewModel.uiState.value.startup)
            // another book's state is no word for this one
            nowPlaying.onStateLoaded("another")
            runCurrent()
            assertEquals(StartupState.Starting, viewModel.uiState.value.startup)
            nowPlaying.onStateLoaded("dune")
            runCurrent()
            assertEquals(StartupState.Ready(session), viewModel.uiState.value.startup)
        }

    @Test
    fun `a mini player whose state never comes holds the splash for its budget, no longer`() =
        runTest(dispatcher) {
            val session = session()
            val book = testAudiobook("dune").copy(coverUrl = "")
            val nowPlaying = nowPlaying(MutableStateFlow(PlaybackState(audiobook = book, isRestored = true)))
            val viewModel = startup(FakeSessionStore(session), cachedLibrary(), nowPlaying = nowPlaying)
            viewModel.onThemeLoaded()
            advanceTimeBy(STARTUP_BUDGET_MILLIS - 1)
            assertEquals(StartupState.Starting, viewModel.uiState.value.startup)
            advanceTimeBy(2)
            assertEquals(StartupState.Ready(session), viewModel.uiState.value.startup)
        }

    @Test
    fun `an expired token is never refreshed on the way to Home, however slow the server`() =
        runTest(dispatcher) {
            audiobooks.setAudiobooks("lib-1", listOf(testAudiobook("dune")))
            audiobooks.setSyncStatus("lib-1", SyncStatus.Success(lastSyncedAtMillis = 1L))
            val expired = session().copy(accessTokenExpiresAtEpochSeconds = 1L)
            val sessions = FakeSessionStore(expired)
            val auth = SlowAuthRepository(answersAfterMillis = 45_000)
            val viewModel = startup(sessions, cachedLibrary(), auth = auth)
            viewModel.onThemeLoaded()
            advanceTimeBy(200)
            assertEquals(StartupState.Ready(expired), viewModel.uiState.value.startup)
            assertTrue(snapshot.shelves.value?.content is ScreenState.Content)
            assertEquals(0, auth.refreshCalls)
        }

    @Test
    fun `a database that never answers holds the splash for the budget, then Home opens without its shelves`() =
        runTest(dispatcher) {
            val session = session()
            val viewModel = startup(FakeSessionStore(session), NeverAnsweringLibraries())
            viewModel.onThemeLoaded()
            advanceTimeBy(STARTUP_BUDGET_MILLIS - 1)
            assertEquals(StartupState.Starting, viewModel.uiState.value.startup)
            advanceTimeBy(2)
            assertEquals(StartupState.Ready(session), viewModel.uiState.value.startup)
            assertEquals(null, snapshot.shelves.value)
        }

    @Test
    fun `a selected library that never synced opens Home, loading online and not synced offline`() =
        runTest(dispatcher) {
            val session = session()
            val viewModel = startup(FakeSessionStore(session), cachedLibrary())
            viewModel.onThemeLoaded()
            advanceTimeBy(1)
            assertEquals(StartupState.Ready(session), viewModel.uiState.value.startup)
            assertEquals(ScreenState.Loading, snapshot.shelves.value?.content)
            connectivity.setConnected(false)
            runCurrent()
            assertEquals(StartupState.Ready(session), viewModel.uiState.value.startup)
            assertEquals(ScreenState.Error(CatalogError.CONNECTIVITY_UNAVAILABLE), snapshot.shelves.value?.content)
        }

    @Test
    fun `with no library on the device, offline, it's the startup error at once`() =
        runTest(dispatcher) {
            connectivity.setConnected(false)
            val session = session()
            val viewModel = startup(FakeSessionStore(session), FakeLibraryRepository())
            viewModel.onThemeLoaded()
            advanceTimeBy(1)
            assertEquals(
                StartupState.CatalogLoadError(session, CatalogError.CONNECTIVITY_UNAVAILABLE),
                viewModel.uiState.value.startup,
            )
        }

    @Test
    fun `a first load that fails with no library on the device leaves Home for the startup error, and says so`() =
        runTest(dispatcher) {
            ShownErrors.forgetAll()
            val logged = CapturingTree().also(Timber::plant)
            try {
                val session = session()
                val sessions = FakeSessionStore(session)
                val libraries = FakeLibraryRepository(refreshResult = DomainResult.Failure(CatalogError.NETWORK))
                val viewModel = startup(sessions, libraries)
                viewModel.onThemeLoaded()
                advanceTimeBy(1)
                // the first load runs in the background meanwhile; Home waits for it as Loading
                assertEquals(StartupState.Ready(session), viewModel.uiState.value.startup)
                refresh(sessions, libraries)(force = false)
                runCurrent()
                assertEquals(StartupState.CatalogLoadError(session, CatalogError.NETWORK), viewModel.uiState.value.startup)
                assertEquals(listOf("Showed error NETWORK on Startup"), logged.entries.map { it.message })
            } finally {
                Timber.uproot(logged)
            }
        }

    @Test
    fun `a server with no audiobook library opens Home on its empty state, not the startup error`() =
        runTest(dispatcher) {
            val session = session()
            val sessions = FakeSessionStore(session)
            val libraries = FakeLibraryRepository(refreshResult = DomainResult.Failure(CatalogError.NO_AUDIOBOOK_LIBRARIES))
            val viewModel = startup(sessions, libraries)
            viewModel.onThemeLoaded()
            refresh(sessions, libraries)(force = false)
            advanceUntilIdle()
            assertEquals(StartupState.Ready(session), viewModel.uiState.value.startup)
            assertEquals(ScreenState.Empty, snapshot.shelves.value?.content)
        }

    @Test
    fun `Retry on the startup error stays there while it loads, and opens Home once a library comes`() =
        runTest(dispatcher) {
            connectivity.setConnected(false)
            val session = session()
            val libraries = GatedLibraries(FakeLibraryRepository())
            val viewModel = startup(FakeSessionStore(session), libraries)
            viewModel.onThemeLoaded()
            advanceTimeBy(1)
            assertTrue(viewModel.uiState.value.startup is StartupState.CatalogLoadError)
            connectivity.setConnected(true)
            libraries.answer = CompletableDeferred()
            viewModel.retryCatalogBootstrap()
            runCurrent()
            assertTrue(libraries.askedByUser)
            assertEquals(setOf(StartupAction.LOAD_CATALOG), viewModel.uiState.value.runningActions)
            assertTrue(viewModel.uiState.value.startup is StartupState.CatalogLoadError)
            libraries.inner.librariesFlow.value = listOf(main)
            libraries.answer?.complete(Unit)
            advanceUntilIdle()
            assertEquals(StartupState.Ready(session), viewModel.uiState.value.startup)
        }

    @Test
    fun `logging out from the startup error logs a step that failed, with its cause`() =
        runTest(dispatcher) {
            connectivity.setConnected(false)
            val sessions = FakeSessionStore(session())
            val playerGone = IllegalStateException("player gone")
            val viewModel = startup(sessions, FakeLibraryRepository(), PlayerLogoutHandler { throw playerGone })
            viewModel.onThemeLoaded()
            advanceUntilIdle()
            val logged = CapturingTree().also(Timber::plant)
            try {
                viewModel.logout()
                advanceUntilIdle()
                val entry = logged.entries.single()
                assertEquals(Log.WARN, entry.priority)
                assertEquals("Logging out: STOP_PLAYBACK failed", entry.message.lines().first())
                assertSame(playerGone, entry.throwable)
                assertEquals(StartupState.SignedOut, viewModel.uiState.value.startup)
            } finally {
                Timber.uproot(logged)
            }
        }

    @Test
    fun `with offline mode on, turning it off from the startup error loads the catalog`() =
        runTest(dispatcher) {
            settings.setOfflineMode(true)
            connectivity.setConnected(false)
            val session = session()
            val libraries = FakeLibraryRepository()
            val viewModel = startup(FakeSessionStore(session), libraries)
            viewModel.onThemeLoaded()
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.startup is StartupState.CatalogLoadError)
            assertTrue(viewModel.uiState.value.isOfflineMode)
            var asked = false
            libraries.onRefresh = {
                asked = AskedByUser.isCurrent()
                libraries.librariesFlow.value = listOf(main)
            }
            viewModel.turnOffOfflineModeAndRetry()
            connectivity.setConnected(true)
            advanceUntilIdle()
            assertTrue(asked)
            assertFalse(settings.state.value.useOfflineMode)
            assertFalse(viewModel.uiState.value.isOfflineMode)
            assertEquals(StartupState.Ready(session), viewModel.uiState.value.startup)
        }

    @Test
    fun `two Retry taps load the catalog once, and nothing else starts until it's done`() =
        runTest(dispatcher) {
            connectivity.setConnected(false)
            val session = session()
            val sessions = FakeSessionStore(session)
            val libraries = GatedLibraries(FakeLibraryRepository())
            val viewModel = startup(sessions, libraries)
            viewModel.onThemeLoaded()
            advanceUntilIdle()
            connectivity.setConnected(true)
            libraries.answer = CompletableDeferred()
            viewModel.retryCatalogBootstrap()
            viewModel.retryCatalogBootstrap()
            runCurrent()
            assertEquals(setOf(StartupAction.LOAD_CATALOG), viewModel.uiState.value.runningActions)
            viewModel.retryCatalogBootstrap()
            viewModel.logout()
            libraries.answer?.complete(Unit)
            advanceUntilIdle()
            assertEquals(1, libraries.inner.refreshCallCount)
            assertEquals(emptySet<StartupAction>(), viewModel.uiState.value.runningActions)
            assertEquals(session, sessions.session.first())
        }

    @Test
    fun `Turn off offline mode tapped twice loads the catalog once`() =
        runTest(dispatcher) {
            settings.setOfflineMode(true)
            connectivity.setConnected(false)
            val libraries = FakeLibraryRepository()
            val viewModel = startup(FakeSessionStore(session()), libraries)
            viewModel.onThemeLoaded()
            advanceUntilIdle()
            viewModel.turnOffOfflineModeAndRetry()
            viewModel.turnOffOfflineModeAndRetry()
            advanceUntilIdle()
            assertEquals(1, libraries.refreshCallCount)
            assertFalse(settings.state.value.useOfflineMode)
        }

    @Test
    fun `Log out tapped twice logs out once, and the screen shows it until it's done`() =
        runTest(dispatcher) {
            connectivity.setConnected(false)
            var stops = 0
            val stopped = CompletableDeferred<Unit>()
            val viewModel =
                startup(
                    FakeSessionStore(session()),
                    FakeLibraryRepository(),
                    PlayerLogoutHandler {
                        stops++
                        stopped.await()
                    },
                )
            viewModel.onThemeLoaded()
            advanceUntilIdle()
            viewModel.logout()
            viewModel.logout()
            runCurrent()
            assertEquals(setOf(StartupAction.LOG_OUT), viewModel.uiState.value.runningActions)
            viewModel.logout()
            stopped.complete(Unit)
            advanceUntilIdle()
            assertEquals(1, stops)
            assertEquals(StartupState.SignedOut, viewModel.uiState.value.startup)
            assertEquals(emptySet<StartupAction>(), viewModel.uiState.value.runningActions)
        }

    @Test
    fun `a refreshed token keeps Home, with the new session`() =
        runTest(dispatcher) {
            val session = session()
            val sessions = FakeSessionStore(session)
            val viewModel = startup(sessions, cachedLibrary())
            viewModel.onThemeLoaded()
            advanceTimeBy(1)
            val refreshed = session.copy(accessToken = "token-2")
            sessions.saveSession(refreshed)
            runCurrent()
            assertEquals(StartupState.Ready(refreshed), viewModel.uiState.value.startup)
        }

    @Test
    fun `a sign-in after signing out opens Home on the new sign-in's own shelves`() =
        runTest(dispatcher) {
            val sessions = FakeSessionStore(initialSession = null)
            val viewModel = startup(sessions, cachedLibrary())
            viewModel.onThemeLoaded()
            advanceUntilIdle()
            assertEquals(StartupState.SignedOut, viewModel.uiState.value.startup)
            val session = session()
            sessions.saveSession(session)
            advanceTimeBy(1)
            assertEquals(StartupState.Ready(session), viewModel.uiState.value.startup)
            assertEquals(session.signInKey, snapshot.shelves.value?.signInKey)
        }

    @Test
    fun `a sign-in waits for that sign-in's own last book before Home opens`() =
        runTest(dispatcher) {
            val sessions = FakeSessionStore(initialSession = null)
            val restoredFor = MutableStateFlow<String?>(null)
            val asked = mutableListOf<String>()
            val lastBook =
                LastBookRestore { signInKey ->
                    asked += signInKey
                    restoredFor.first { it == signInKey }
                }
            val viewModel = startup(sessions, cachedLibrary(), lastBook = lastBook)
            viewModel.onThemeLoaded()
            advanceUntilIdle()
            assertEquals(StartupState.SignedOut, viewModel.uiState.value.startup)
            val session = session().copy(signInId = "sign-in-2")
            sessions.saveSession(session)
            advanceTimeBy(1_000)
            assertEquals(listOf("sign-in-2"), asked)
            assertEquals(StartupState.SignedOut, viewModel.uiState.value.startup)
            restoredFor.value = "sign-in-2"
            runCurrent()
            assertEquals(StartupState.Ready(session), viewModel.uiState.value.startup)
        }

    @Test
    fun `startup logout finishes cleanup after the activity's view model is destroyed`() =
        runTest(dispatcher) {
            val sessions = FakeSessionStore(session())
            val cleaning = CompletableDeferred<Unit>()
            val finish = CompletableDeferred<Unit>()
            val viewModel =
                startup(
                    sessions,
                    cachedLibrary(),
                    logoutDownloadStore =
                        DownloadStore {
                            cleaning.complete(Unit)
                            finish.await()
                        },
                )
            viewModel.onThemeLoaded()
            advanceUntilIdle()
            viewModel.logout()
            cleaning.await()
            assertNull(sessions.session.first())
            viewModel.viewModelScope.cancel()
            finish.complete(Unit)
            advanceUntilIdle()
            assertNull(sessions.dataOwner())
        }

    private lateinit var snapshot: HomeShelvesSnapshot

    private fun TestScope.startup(
        sessions: FakeSessionStore,
        libraries: LibraryRepository,
        playerLogoutHandler: PlayerLogoutHandler = PlayerLogoutHandler { },
        auth: AuthRepository = SlowAuthRepository(answersAfterMillis = 0),
        lastBook: LastBookRestore = LastBookRestore { },
        nowPlaying: NowPlayingReadiness = nowPlaying(MutableStateFlow(PlaybackState())),
        logoutDownloadStore: DownloadStore = DownloadStore { },
    ): SplashViewModel {
        // the device answers at once, as Room does on its own threads, rather than queued behind the test
        val device = UnconfinedTestDispatcher(testScheduler)
        snapshot =
            HomeShelvesSnapshot(
                ObserveHomeShelvesUseCase(sessions, libraries, audiobooks, connectivity, tracker, settings, WallClock.System),
                CoroutineScope(backgroundScope.coroutineContext + device),
                device,
            )
        return SplashViewModel(
            observeSessionUseCase = ObserveSessionUseCase(sessions),
            logoutUserUseCase = logoutUseCase(sessions, playerLogoutHandler, logoutDownloadStore),
            refreshHomeCatalogUseCase = refresh(sessions, libraries, auth),
            homeShelves = snapshot,
            listening = ListeningSnapshot(listening, CoroutineScope(backgroundScope.coroutineContext + device)),
            catalogAvailability =
                CatalogAvailabilitySource(
                    connectivity,
                    settings,
                    DownloadedBooksSnapshot(
                        ObserveDownloadedBooksUseCase(downloads),
                        CoroutineScope(backgroundScope.coroutineContext + device),
                    ),
                    CoroutineScope(backgroundScope.coroutineContext + device),
                ),
            appSettingsStore = settings,
            connectivityObserver = connectivity,
            lastBookRestore = lastBook,
            nowPlaying = nowPlaying,
            applicationScope = applicationScope,
            mainDispatcher = dispatcher,
        )
    }

    /** The mini player's readiness for whatever [player] has, with the cover theme off: no image to read here. */
    private fun TestScope.nowPlaying(player: MutableStateFlow<PlaybackState>): NowPlayingReadiness {
        val connection = mockk<PlaybackConnection>()
        every { connection.playbackState } returns player
        return NowPlayingReadiness(
            connection,
            FakeAppSettingsStore(AppSettings(useCoverTheme = false)),
            mockk(),
            UnconfinedTestDispatcher(testScheduler),
        )
    }

    private fun refresh(
        sessions: FakeSessionStore,
        libraries: LibraryRepository,
        auth: AuthRepository = SlowAuthRepository(answersAfterMillis = 0),
    ) = RefreshHomeCatalogUseCase(
        getValidSessionUseCase = GetValidSessionUseCase(sessions, SessionRefreshCoordinator(sessions, auth)),
        refreshLibrariesUseCase = RefreshLibrariesUseCase(libraries),
        observeSelectedLibraryUseCase = ObserveSelectedLibraryUseCase(libraries),
        observeLibrariesUseCase = ObserveLibrariesUseCase(libraries),
        syncLibraryBooksUseCase = SyncLibraryBooksUseCase(audiobooks) { NOW },
        refreshProgressUseCase = RefreshProgressUseCase(audiobooks),
        refreshTracker = tracker,
        serverReachability = ServerReachability { false },
    )

    private fun cachedLibrary() = FakeLibraryRepository(libraries = listOf(main), selectedLibrary = main)

    private fun session(): LoginSession =
        LoginSession(
            accessToken = "token",
            refreshToken = "refresh-token",
            userId = "user-1",
            username = "demo",
            baseUrl = "https://example.com",
            signInId = "sign-in-1",
        )

    private companion object {
        const val NOW = 1_700_000_000_000L
    }
}

/** A server that takes [answersAfterMillis] to answer a token refresh. */
private class SlowAuthRepository(
    private val answersAfterMillis: Long,
) : AuthRepository {
    var refreshCalls = 0

    override suspend fun login(
        baseUrl: String,
        username: String,
        password: String,
    ): LoginResult = LoginResult.Success(LoginData("token", "refresh-token", "user-1"))

    override suspend fun refreshSession(
        baseUrl: String,
        refreshToken: String,
    ): LoginResult {
        refreshCalls++
        delay(answersAfterMillis)
        return LoginResult.Success(LoginData("token-2", "refresh-token", "user-1"))
    }
}

/** Downloads whose query never answers. */
private class NeverAnsweringDownloads : DownloadRepository by FakeDownloadRepository() {
    override fun observeDownloadedBooks(): Flow<List<DownloadedBook>> = flow { awaitCancellation() }
}

/** A database whose library query never answers. */
private class NeverAnsweringLibraries : LibraryRepository by FakeLibraryRepository() {
    override fun observeLibraries(): Flow<List<AudiobookLibrary>> = flow { awaitCancellation() }
}

/** Library refreshes that answer only once [answer] completes, when it's set. */
private class GatedLibraries(
    val inner: FakeLibraryRepository,
) : LibraryRepository by inner {
    var answer: CompletableDeferred<Unit>? = null
    var askedByUser = false
        private set

    override suspend fun refreshLibraries(
        baseUrl: String,
        accessToken: String,
    ): DomainResult<LibraryListRefresh> {
        askedByUser = AskedByUser.isCurrent()
        val result = inner.refreshLibraries(baseUrl, accessToken)
        answer?.await()
        return result
    }
}

private fun logoutUseCase(
    sessions: FakeSessionStore,
    playerLogoutHandler: PlayerLogoutHandler,
    downloadStore: DownloadStore = DownloadStore { },
) = LogoutUserUseCase(
    playerLogoutHandler = playerLogoutHandler,
    sessionStore = sessions,
    pendingBookmarksFlusher = PendingBookmarksFlusher { },
    pendingListeningFlusher = PendingListeningFlusher { },
    sessionChangeLock = SessionChangeLock(),
    clearAccountData =
        ClearAccountDataUseCase(downloadStore, CoverArtCache { }, LocalCatalogCleaner { }, AccountDataLock(), FakeLastBookStore()),
)
