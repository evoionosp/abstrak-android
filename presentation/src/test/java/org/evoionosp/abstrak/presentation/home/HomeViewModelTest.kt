package org.evoionosp.abstrak.presentation.home
import android.util.Log
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeoutOrNull
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.repository.AudiobookRepository
import org.evoionosp.abstrak.domain.catalog.CatalogRefreshTracker
import org.evoionosp.abstrak.domain.catalog.model.LibrarySort
import org.evoionosp.abstrak.domain.catalog.model.LibraryView
import org.evoionosp.abstrak.domain.catalog.usecase.ObserveHomeShelvesUseCase
import org.evoionosp.abstrak.domain.catalog.usecase.RefreshHomeCatalogResult
import org.evoionosp.abstrak.domain.catalog.usecase.RefreshHomeCatalogUseCase
import org.evoionosp.abstrak.domain.library.model.AudiobookLibrary
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.library.model.SyncStatus
import org.evoionosp.abstrak.domain.library.repository.LibraryRepository
import org.evoionosp.abstrak.domain.library.usecase.SelectLibraryUseCase
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.usecase.ObserveSessionUseCase
import org.evoionosp.abstrak.domain.settings.AppSettings
import org.evoionosp.abstrak.domain.settings.AppSettingsStore
import org.evoionosp.abstrak.domain.testing.FakeAppSettingsStore
import org.evoionosp.abstrak.domain.testing.FakeAudiobookRepository
import org.evoionosp.abstrak.domain.testing.FakeConnectivityObserver
import org.evoionosp.abstrak.domain.testing.FakeLibraryRepository
import org.evoionosp.abstrak.domain.testing.FakeListeningStatsRepository
import org.evoionosp.abstrak.domain.testing.FakeLocalNetworkAccess
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.domain.testing.testListeningHistory
import org.evoionosp.abstrak.domain.testing.testRefreshListeningStatsUseCase
import org.evoionosp.abstrak.domain.time.WallClock
import org.evoionosp.abstrak.playback.PlaybackConnection
import org.evoionosp.abstrak.playback.PlaybackState
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.snackbar.SnackbarType
import org.evoionosp.abstrak.presentation.testing.CapturingTree
import org.evoionosp.abstrak.presentation.ui.catalog.HomeShelvesSnapshot
import org.evoionosp.abstrak.presentation.ui.catalog.LibraryShelves
import org.evoionosp.abstrak.presentation.ui.catalog.LibraryViewAction
import org.evoionosp.abstrak.presentation.ui.localnetwork.LocalNetworkPrompt
import org.evoionosp.abstrak.presentation.ui.message.ShownErrors
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarMessage
import org.evoionosp.abstrak.presentation.ui.message.UiText
import org.evoionosp.abstrak.presentation.ui.settings.AppSettingsSnapshot
import org.evoionosp.abstrak.presentation.ui.state.ScreenState
import org.evoionosp.abstrak.presentation.ui.stats.ListeningSnapshot
import org.evoionosp.abstrak.presentation.ui.sync.SyncIndicator
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import timber.log.Timber

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {
    private val unconfined = UnconfinedTestDispatcher()
    private var snapshotScope = CoroutineScope(SupervisorJob() + unconfined)
    private val shelf = AudiobookLibrary(id = "lib-1", name = "Shelf", isSelected = true)
    private val attic = AudiobookLibrary(id = "lib-2", name = "Attic", isSelected = false)
    private val synced = SyncStatus.Success(lastSyncedAtMillis = 1_000L)
    private val sessions = FakeSessionStore(LoginSession("token", null, "user-1", "demo", "https://example.com", signInId = "sign-in-1"))
    private val libraries = FakeLibraryRepository(libraries = listOf(shelf, attic), selectedLibrary = shelf)
    private val audiobooks = FakeAudiobookRepository()
    private val listening = FakeListeningStatsRepository()
    private val viewSettings = FakeAppSettingsStore()
    private val connectivity = FakeConnectivityObserver(initiallyConnected = true)
    private var clock = WallClock { NOON }

    @Before
    fun setUp() {
        Dispatchers.setMain(unconfined)
    }

    @After
    fun tearDown() {
        snapshotScope.cancel()
        Dispatchers.resetMain()
    }

    @Test
    fun `the first state is the shelves the splash read, before anything else runs`() {
        audiobooks.setAudiobooks("lib-1", listOf(book("dune")))
        audiobooks.continueListening = listOf(book("dune"))
        audiobooks.setSyncStatus("lib-1", synced)
        val snapshot = snapshot()
        // nothing the view model launches gets to run before its first state is read
        Dispatchers.setMain(StandardTestDispatcher())
        val state = homeViewModel(snapshot = snapshot).uiState.value
        assertEquals(listOf("dune"), state.shelves().continueListening.map { it.id })
        assertEquals(listOf("dune"), state.shelves().recentlyAdded.map { it.id })
        assertEquals(SyncIndicator.Known(synced), state.syncIndicator)
        assertEquals("Shelf", state.selectedLibraryName)
    }

    @Test
    fun `before the device's shelves are read, Home is loading, with no cloud and no empty lists`() {
        val state = homeViewModel(snapshot = snapshot(libraries = NeverAnswering(libraries))).uiState.value
        assertEquals(ScreenState.Loading, state.content)
        assertEquals(SyncIndicator.Unknown, state.syncIndicator)
    }

    @Test
    fun `the selected library's books split into audiobooks and ebooks`() {
        audiobooks.setAudiobooks("lib-1", listOf(book("dune"), book("manual", hasAudio = false), book("emma")))
        audiobooks.setSyncStatus("lib-1", synced)
        val state = homeViewModel().uiState.value
        assertEquals(
            listOf("dune", "emma"),
            state
                .shelves()
                .audiobooks
                .flatMap { it.books }
                .map { it.id },
        )
        assertEquals(
            listOf("manual"),
            state
                .shelves()
                .ebooks
                .flatMap { it.books }
                .map { it.id },
        )
    }

    @Test
    fun `the shelves hold the books with audio, and the library stats still cover every book`() {
        audiobooks.setAudiobooks("lib-1", listOf(book("dune"), book("manual", hasAudio = false)))
        audiobooks.setSyncStatus("lib-1", synced)
        val state = homeViewModel().uiState.value
        assertEquals(listOf("dune"), state.shelves().recentlyAdded.map { it.id })
        assertEquals(listOf("dune"), state.shelves().discover.map { it.id })
        assertEquals(2, state.shelves().authorCount)
    }

    @Test
    fun `the shelves the splash read are the ones Home keeps drawing, and the next launch that day draws`() {
        val library = (1..30).map { book("book-$it").copy(addedAtMillis = it * 1_000L) }
        audiobooks.setAudiobooks("lib-1", library)
        audiobooks.deviceProgress.value =
            mapOf("book-3" to PlaybackProgress(60.0, 300.0, isFinished = false, lastUpdateMillis = 1L))
        audiobooks.setSyncStatus("lib-1", synced)
        val viewModel = homeViewModel()
        val first = viewModel.uiState.value.shelves()
        audiobooks.setSyncStatus("lib-1", SyncStatus.Syncing(lastSyncedAtMillis = 1_000L))
        audiobooks.setSyncStatus("lib-1", synced)
        assertEquals(
            first.recentlyAdded,
            viewModel.uiState.value
                .shelves()
                .recentlyAdded,
        )
        assertEquals(
            first.discover,
            viewModel.uiState.value
                .shelves()
                .discover,
        )
        // a launch later that day: a new snapshot, the same shelves
        clock = WallClock { NOON + 6 * 3_600_000L }
        val relaunched = homeViewModel(snapshot = snapshot()).uiState.value.shelves()
        assertEquals(first.recentlyAdded, relaunched.recentlyAdded)
        assertEquals(first.discover, relaunched.discover)
        assertEquals((30 downTo 19).map { "book-$it" }, first.recentlyAdded.map { it.id })
        assertFalse(first.discover.any { it.id == "book-3" })
    }

    @Test
    fun `a sync running, done or failed keeps the books on screen`() {
        audiobooks.setAudiobooks("lib-1", listOf(book("dune")))
        audiobooks.setSyncStatus("lib-1", synced)
        val viewModel = homeViewModel()
        val books = viewModel.uiState.value.content
        audiobooks.setSyncStatus("lib-1", SyncStatus.Syncing(lastSyncedAtMillis = 1_000L))
        assertEquals(books, viewModel.uiState.value.content)
        assertEquals(SyncIndicator.Known(SyncStatus.Syncing(1_000L)), viewModel.uiState.value.syncIndicator)
        audiobooks.setSyncStatus("lib-1", SyncStatus.Stale(1_000L, CatalogError.NETWORK))
        assertEquals(books, viewModel.uiState.value.content)
        audiobooks.setSyncStatus("lib-1", SyncStatus.Success(lastSyncedAtMillis = 2_000L))
        assertEquals(books, viewModel.uiState.value.content)
    }

    @Test
    fun `a library is empty only once a sync of it finished and found nothing`() {
        val viewModel = homeViewModel()
        assertEquals(ScreenState.Loading, viewModel.uiState.value.content)
        audiobooks.setSyncStatus("lib-1", SyncStatus.Syncing())
        assertEquals(ScreenState.Loading, viewModel.uiState.value.content)
        audiobooks.setSyncStatus("lib-1", synced)
        assertEquals(ScreenState.Empty, viewModel.uiState.value.content)
    }

    @Test
    fun `offline, a library that never synced says so instead of loading`() {
        connectivity.setConnected(false)
        val state = homeViewModel().uiState.value
        assertEquals(ScreenState.Error(CatalogError.CONNECTIVITY_UNAVAILABLE), state.content)
        assertEquals(listOf("lib-1", "lib-2"), state.libraries.map { it.id })
    }

    @Test
    fun `a library switch shows the new library's name only with its own books, shelf and sync status`() {
        audiobooks.setAudiobooks("lib-1", listOf(book("dune")))
        audiobooks.continueListening = listOf(book("dune"))
        audiobooks.setSyncStatus("lib-1", synced)
        val atticBooks = MutableSharedFlow<List<Audiobook>>()
        val viewModel =
            homeViewModel(
                snapshot =
                    snapshot(
                        audiobookRepository =
                            object : AudiobookRepository by audiobooks {
                                override fun observeAudiobooks(libraryId: String): Flow<List<Audiobook>> =
                                    if (libraryId == "lib-2") atticBooks else audiobooks.observeAudiobooks(libraryId)
                            },
                    ),
            )
        audiobooks.setSyncStatus("lib-2", SyncStatus.Syncing())
        runBlocking { libraries.selectLibrary("lib-2") }
        // the new library's books haven't come yet: everything still shows the last library
        viewModel.uiState.value.let { state ->
            assertEquals("Shelf", state.selectedLibraryName)
            assertEquals(
                listOf("dune"),
                state
                    .shelves()
                    .audiobooks
                    .flatMap { it.books }
                    .map { it.id },
            )
            assertEquals(SyncIndicator.Known(synced), state.syncIndicator)
        }
        runBlocking { atticBooks.emit(listOf(book("emma", libraryId = "lib-2"))) }
        viewModel.uiState.value.let { state ->
            assertEquals("Attic", state.selectedLibraryName)
            assertEquals("lib-2", state.selectedLibraryId)
            // its first sync is still running
            assertEquals(ScreenState.Loading, state.content)
            assertEquals(SyncIndicator.Known(SyncStatus.Syncing()), state.syncIndicator)
        }
    }

    @Test
    fun `a refresh while offline warns that it shows what's saved`() =
        runTest {
            useBackgroundSnapshots()
            val snackbar = SnackbarController()
            val viewModel =
                homeViewModel(snackbar = snackbar, refresh = failure(CatalogError.CONNECTIVITY_UNAVAILABLE))
            viewModel.refresh()
            assertEquals(
                SnackbarMessage(UiText.Resource(R.string.catalog_offline), SnackbarType.WARNING),
                snackbar.messages.first(),
            )
        }

    @Test
    fun `a refresh that fails leaves a breadcrumb of the error shown, once for repeats`() =
        runTest {
            useBackgroundSnapshots()
            ShownErrors.forgetAll()
            val logged = CapturingTree().also(Timber::plant)
            try {
                val viewModel = homeViewModel(refresh = failure(CatalogError.NETWORK))
                viewModel.refresh()
                viewModel.refresh()
                assertEquals(
                    listOf(CapturingTree.Entry(Log.INFO, "Showed error NETWORK on Library refresh", null)),
                    logged.entries,
                )
            } finally {
                Timber.uproot(logged)
            }
        }

    @Test
    fun `a refresh the server doesn't answer, the phone online, says it couldn't reach the server`() =
        runTest {
            useBackgroundSnapshots()
            val snackbar = SnackbarController()
            val viewModel = homeViewModel(snackbar = snackbar, refresh = failure(CatalogError.NETWORK))
            viewModel.refresh()
            assertEquals(
                SnackbarMessage(UiText.Resource(R.string.error_server_unreachable), SnackbarType.ERROR),
                snackbar.messages.first(),
            )
        }

    @Test
    fun `a refresh Android held back for the want of local network access asks for it instead of a network error`() =
        runTest {
            useBackgroundSnapshots()
            val snackbar = SnackbarController()
            val viewModel = homeViewModel(snackbar = snackbar, refresh = failure(CatalogError.LOCAL_NETWORK_ACCESS))
            viewModel.refresh()
            val message = snackbar.messages.first()
            assertEquals(UiText.Resource(R.string.local_network_needed), message.text)
            assertEquals(SnackbarType.WARNING, message.type)
            assertEquals(UiText.Resource(R.string.local_network_allow), message.action?.label)
        }

    @Test
    fun `pull to refresh forces a library sync`() =
        runTest {
            useBackgroundSnapshots()
            val refresh = succeeding()
            homeViewModel(refresh = refresh).refresh()
            coVerify(exactly = 1) { refresh(force = true) }
        }

    @Test
    fun `coming back to the app syncs the library only when it is due`() =
        runTest {
            useBackgroundSnapshots()
            val refresh = succeeding()
            homeViewModel(refresh = refresh).refreshSilently()
            coVerify(exactly = 1) { refresh(force = false) }
        }

    @Test
    fun `the first state has the listening the splash read, and follows it from there`() {
        val today = java.time.LocalDate.of(2026, 12, 1)
        listening.history.value = testListeningHistory(today to 84L)
        val snapshot = ListeningSnapshot(listening, snapshotScope)
        Dispatchers.setMain(StandardTestDispatcher())
        val viewModel = homeViewModel(listeningSnapshot = snapshot)
        assertEquals(testListeningHistory(today to 84L), viewModel.uiState.value.listening)
        Dispatchers.setMain(unconfined)
        val following = homeViewModel(listeningSnapshot = snapshot)
        listening.history.value = testListeningHistory(today to 90L)
        assertEquals(testListeningHistory(today to 90L), following.uiState.value.listening)
    }

    @Test
    fun `pull to refresh reads the listening stats too, whatever comes of the library, and coming back only old ones`() =
        runTest {
            useBackgroundSnapshots()
            listening.history.value = testListeningHistory(readAtMillis = NOON)
            listening.refreshResult = DomainResult.Failure(CatalogError.NETWORK)
            val snackbar = SnackbarController()
            val viewModel = homeViewModel(snackbar = snackbar, refresh = succeeding())
            viewModel.refreshSilently()
            assertEquals(0, listening.refreshes.size)
            viewModel.refresh()
            assertEquals(1, listening.refreshes.size)
            // stats that can't be read say nothing: the ones on the device stay
            assertNull(withTimeoutOrNull(1_000) { snackbar.messages.first() })
            homeViewModel(refresh = failure(CatalogError.NETWORK)).refresh()
            assertEquals(2, listening.refreshes.size)
        }

    @Test
    fun `switching library syncs it only when it is due`() =
        runTest {
            useBackgroundSnapshots()
            val refresh = succeeding()
            val selectLibrary = mockk<SelectLibraryUseCase>()
            coEvery { selectLibrary("lib-2") } returns DomainResult.Success(Unit)
            val viewModel = homeViewModel(refresh = refresh, selectLibrary = selectLibrary)
            viewModel.onLibrarySelected("lib-2")
            coVerify(exactly = 1) { refresh(force = false) }
        }

    @Test
    fun `pull to refresh in offline mode explains why it cannot sync instead of trying`() =
        runTest {
            useBackgroundSnapshots()
            val snackbar = SnackbarController()
            val refresh = succeeding()
            val viewModel =
                homeViewModel(
                    snackbar = snackbar,
                    refresh = refresh,
                    settings = FakeAppSettingsStore(AppSettings(useOfflineMode = true)),
                )
            viewModel.refresh()
            assertEquals(
                SnackbarMessage(UiText.Resource(R.string.library_sync_offline_mode_on), SnackbarType.WARNING),
                snackbar.messages.first(),
            )
            assertFalse(viewModel.uiState.value.isRefreshing)
            coVerify(exactly = 0) { refresh(any()) }
        }

    @Test
    fun `with offline mode on, the first state says so from the settings in memory`() {
        val settings = FakeAppSettingsStore(AppSettings(useOfflineMode = true))
        val inMemory = AppSettingsSnapshot(settings, CoroutineScope(SupervisorJob() + unconfined))
        // as the device's store does, a new read answers only after the first frame
        val store =
            object : AppSettingsStore by settings {
                override val settings: Flow<AppSettings> = flow { awaitCancellation() }
            }
        val viewModel = homeViewModel(settings = store, settingsSnapshot = inMemory)
        assertTrue(viewModel.uiState.value.isOfflineMode)
    }

    @Test
    fun `the library's options are saved, show in the state, and arrange the books`() {
        audiobooks.setAudiobooks("lib-1", listOf(book("dune"), book("emma")))
        audiobooks.setSyncStatus("lib-1", synced)
        audiobooks.deviceProgress.value = mapOf("dune" to PlaybackProgress(3_600.0, 3_600.0, isFinished = true))
        val viewModel = homeViewModel(settings = viewSettings)
        assertFalse(viewModel.uiState.value.isHidingFinished)
        viewModel.changeLibraryView(LibraryViewAction.ShowAsList(true))
        viewModel.changeLibraryView(LibraryViewAction.GroupBySeries(true))
        viewModel.changeLibraryView(LibraryViewAction.SortBy(LibrarySort.By.AUTHOR))
        viewModel.changeLibraryView(LibraryViewAction.SortBy(LibrarySort.By.AUTHOR))
        viewModel.changeLibraryView(LibraryViewAction.HideFinished(true))
        val view = LibraryView(true, "lib-1", true, LibrarySort(LibrarySort.By.AUTHOR, isDescending = true))
        assertEquals(view, viewModel.uiState.value.libraryView)
        assertEquals(view, viewSettings.state.value.libraryView)
        assertTrue(viewModel.uiState.value.isHidingFinished)
        val shelves = viewModel.uiState.value.shelves()
        assertEquals(listOf("emma"), shelves.audiobooks.flatMap { it.books }.map { it.id })
        // the stats still speak of every book
        assertEquals(listOf(2, 2, 2.0), listOf(shelves.bookCount, shelves.authorCount, shelves.durationHours))
        viewModel.changeLibraryView(LibraryViewAction.HideFinished(false))
        assertEquals(
            2,
            viewModel.uiState.value
                .shelves()
                .audiobooks
                .sumOf { it.books.size },
        )
    }

    @Test
    fun `offline mode shows in the state as it's turned on`() =
        runTest(unconfined) {
            useBackgroundSnapshots()
            val settings = FakeAppSettingsStore()
            val viewModel = homeViewModel(settings = settings)
            assertFalse(viewModel.uiState.value.isOfflineMode)
            settings.setOfflineMode(true)
            assertTrue(viewModel.uiState.value.isOfflineMode)
        }

    private fun failure(error: CatalogError): RefreshHomeCatalogUseCase {
        val refresh = mockk<RefreshHomeCatalogUseCase>()
        coEvery { refresh(any(), any()) } returns RefreshHomeCatalogResult.Failure(error)
        return refresh
    }

    private fun succeeding(): RefreshHomeCatalogUseCase {
        val refresh = mockk<RefreshHomeCatalogUseCase>()
        coEvery { refresh(any(), any()) } returns RefreshHomeCatalogResult.Success
        return refresh
    }

    private fun TestScope.useBackgroundSnapshots() {
        snapshotScope = CoroutineScope(backgroundScope.coroutineContext + unconfined)
    }

    private fun snapshot(
        libraries: LibraryRepository = this.libraries,
        audiobookRepository: AudiobookRepository = audiobooks,
    ) = HomeShelvesSnapshot(
        ObserveHomeShelvesUseCase(sessions, libraries, audiobookRepository, connectivity, CatalogRefreshTracker(), viewSettings, clock),
        snapshotScope,
        unconfined,
    )

    private fun homeViewModel(
        snackbar: SnackbarController = SnackbarController(),
        refresh: RefreshHomeCatalogUseCase = mockk(),
        selectLibrary: SelectLibraryUseCase = mockk(),
        settings: AppSettingsStore = FakeAppSettingsStore(),
        snapshot: HomeShelvesSnapshot = snapshot(),
        settingsSnapshot: AppSettingsSnapshot = AppSettingsSnapshot(settings, CoroutineScope(SupervisorJob() + unconfined)),
        listeningSnapshot: ListeningSnapshot = ListeningSnapshot(listening, snapshotScope),
    ): HomeViewModel {
        val observeSession = mockk<ObserveSessionUseCase>()
        every { observeSession() } returns sessions.session
        val playbackConnection = mockk<PlaybackConnection>(relaxUnitFun = true)
        every { playbackConnection.playbackState } returns MutableStateFlow(PlaybackState())
        return HomeViewModel(
            observeSessionUseCase = observeSession,
            homeShelves = snapshot,
            listening = listeningSnapshot,
            refreshHomeCatalogUseCase = refresh,
            refreshListeningStatsUseCase = testRefreshListeningStatsUseCase(sessions, listening, clock),
            selectLibraryUseCase = selectLibrary,
            appSettingsStore = settings,
            settingsSnapshot = settingsSnapshot,
            playbackConnection = playbackConnection,
            snackbar = snackbar,
            localNetworkPrompt = LocalNetworkPrompt(snackbar, FakeLocalNetworkAccess()),
        )
    }

    private fun HomeUiState.shelves(): LibraryShelves = (content as ScreenState.Content).value

    private fun book(
        id: String,
        hasAudio: Boolean = true,
        libraryId: String = "lib-1",
    ) = Audiobook(
        id = id,
        libraryId = libraryId,
        title = id,
        author = "Author $id",
        coverUrl = "",
        series = null,
        durationInSeconds = if (hasAudio) 3_600L else 0L,
        hasAudio = hasAudio,
    )

    private companion object {
        /** Noon on a day, where the device is. */
        val NOON =
            java.time.LocalDate
                .of(2026, 12, 1)
                .atTime(12, 0)
                .atZone(java.time.ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
    }
}

/** A database whose library query never answers. */
private class NeverAnswering(
    inner: LibraryRepository,
) : LibraryRepository by inner {
    override fun observeLibraries(): Flow<List<AudiobookLibrary>> = kotlinx.coroutines.flow.flow { kotlinx.coroutines.awaitCancellation() }
}
