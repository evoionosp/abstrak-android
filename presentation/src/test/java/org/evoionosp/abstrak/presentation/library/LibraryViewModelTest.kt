package org.evoionosp.abstrak.presentation.library

import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.catalog.CatalogRefreshTracker
import org.evoionosp.abstrak.domain.catalog.model.LibrarySort
import org.evoionosp.abstrak.domain.catalog.model.LibraryView
import org.evoionosp.abstrak.domain.catalog.usecase.ObserveHomeShelvesUseCase
import org.evoionosp.abstrak.domain.catalog.usecase.RefreshHomeCatalogResult
import org.evoionosp.abstrak.domain.catalog.usecase.RefreshHomeCatalogUseCase
import org.evoionosp.abstrak.domain.library.model.AudiobookLibrary
import org.evoionosp.abstrak.domain.library.model.SyncStatus
import org.evoionosp.abstrak.domain.library.usecase.SelectLibraryUseCase
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.settings.AppSettings
import org.evoionosp.abstrak.domain.testing.FakeAppSettingsStore
import org.evoionosp.abstrak.domain.testing.FakeAudiobookRepository
import org.evoionosp.abstrak.domain.testing.FakeConnectivityObserver
import org.evoionosp.abstrak.domain.testing.FakeLibraryRepository
import org.evoionosp.abstrak.domain.testing.FakeListeningStatsRepository
import org.evoionosp.abstrak.domain.testing.FakeLocalNetworkAccess
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.domain.testing.testRefreshListeningStatsUseCase
import org.evoionosp.abstrak.domain.time.WallClock
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogRefresher
import org.evoionosp.abstrak.presentation.ui.catalog.HomeShelvesSnapshot
import org.evoionosp.abstrak.presentation.ui.catalog.LibraryShelves
import org.evoionosp.abstrak.presentation.ui.localnetwork.LocalNetworkPrompt
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.evoionosp.abstrak.presentation.ui.settings.AppSettingsSnapshot
import org.evoionosp.abstrak.presentation.ui.state.ScreenState
import org.evoionosp.abstrak.presentation.ui.sync.SyncIndicator
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModelTest {
    private val unconfined = UnconfinedTestDispatcher()
    private val snapshotScope = CoroutineScope(SupervisorJob() + unconfined)
    private val shelf = AudiobookLibrary(id = "lib-1", name = "Shelf", isSelected = true)
    private val attic = AudiobookLibrary(id = "lib-2", name = "Attic", isSelected = false)
    private val synced = SyncStatus.Success(lastSyncedAtMillis = 1_000L)
    private val sessions = FakeSessionStore(LoginSession("token", null, "user-1", "demo", "https://example.com", signInId = "sign-in-1"))
    private val libraries = FakeLibraryRepository(libraries = listOf(shelf, attic), selectedLibrary = shelf)
    private val audiobooks =
        FakeAudiobookRepository().apply {
            setAudiobooks("lib-1", listOf(book("dune"), book("emma")))
            setSyncStatus("lib-1", synced)
        }
    private val settings = FakeAppSettingsStore()
    private val refreshCatalog = mockk<RefreshHomeCatalogUseCase>()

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
    fun `the first state is the library in memory, arranged as the user last had it, before anything else runs`() {
        settings.state.value = AppSettings(libraryView = LibraryView(asList = true), useOfflineMode = true)
        val shelves = shelves()
        val inMemory = AppSettingsSnapshot(settings, snapshotScope)
        // nothing the view model launches gets to run before its first state is read
        Dispatchers.setMain(StandardTestDispatcher())
        val state = viewModel(shelves, inMemory).uiState.value
        assertEquals(listOf("dune", "emma"), state.books())
        assertEquals("Shelf", state.selectedLibraryName)
        assertEquals(SyncIndicator.Known(synced), state.syncIndicator)
        assertTrue(state.libraryView.asList)
        assertTrue(state.isOfflineMode)
    }

    @Test
    fun `the authors counted are the ones the server names`() {
        audiobooks.setAudiobooks("lib-1", listOf(book("dune"), book("beowulf").copy(author = null)))
        val shelves = viewModel().uiState.value.shelves()
        assertEquals(2 to 1, shelves.bookCount to shelves.authorCount)
    }

    @Test
    fun `the library's options are saved, show in the state, and arrange the books`() {
        audiobooks.deviceProgress.value = mapOf("dune" to PlaybackProgress(3_600.0, 3_600.0, isFinished = true))
        val viewModel = viewModel()
        assertFalse(viewModel.uiState.value.isHidingFinished)
        viewModel.changeLibraryView(LibraryViewAction.ShowAsList(true))
        viewModel.changeLibraryView(LibraryViewAction.GroupBySeries(true))
        viewModel.changeLibraryView(LibraryViewAction.SortBy(LibrarySort.By.AUTHOR))
        viewModel.changeLibraryView(LibraryViewAction.SortBy(LibrarySort.By.AUTHOR))
        viewModel.changeLibraryView(LibraryViewAction.HideFinished(true))
        val view = LibraryView(true, "lib-1", true, LibrarySort(LibrarySort.By.AUTHOR, isDescending = true))
        assertEquals(view, viewModel.uiState.value.libraryView)
        assertEquals(view, settings.state.value.libraryView)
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
    fun `picking another library switches to it, and picking the one shown does nothing`() {
        coEvery { refreshCatalog(any(), any()) } returns RefreshHomeCatalogResult.Success
        val viewModel = viewModel()
        viewModel.onLibrarySelected("lib-1")
        assertEquals(emptyList<String>(), libraries.selectedLibraryIds)
        viewModel.onLibrarySelected("lib-2")
        assertEquals(listOf("lib-2"), libraries.selectedLibraryIds)
        assertEquals("Attic", viewModel.uiState.value.selectedLibraryName)
    }

    @Test
    fun `a pull to refresh shows until it's over, and finding the session over leaves for the sign-in`() {
        val viewModel = viewModel()
        val answer = CompletableDeferred<RefreshHomeCatalogResult>()
        coEvery { refreshCatalog(any(), any()) } coAnswers { answer.await() }
        var leaves = 0
        snapshotScope.launch { viewModel.sessionExpired.collect { leaves++ } }
        viewModel.refresh()
        assertTrue(viewModel.uiState.value.isRefreshing)
        answer.complete(RefreshHomeCatalogResult.SessionExpired)
        assertFalse(viewModel.uiState.value.isRefreshing)
        assertEquals(1, leaves)
    }

    private fun shelves() =
        HomeShelvesSnapshot(
            ObserveHomeShelvesUseCase(
                sessions,
                libraries,
                audiobooks,
                audiobooks,
                FakeConnectivityObserver(initiallyConnected = true),
                CatalogRefreshTracker(),
                settings,
                WallClock { 1_000L },
            ),
            snapshotScope,
            unconfined,
        )

    private fun viewModel(
        shelves: HomeShelvesSnapshot = shelves(),
        settingsSnapshot: AppSettingsSnapshot = AppSettingsSnapshot(settings, snapshotScope),
    ): LibraryViewModel {
        val snackbar = SnackbarController()
        return LibraryViewModel(
            homeShelves = shelves,
            settingsSnapshot = settingsSnapshot,
            appSettingsStore = settings,
            catalogRefresher =
                CatalogRefresher(
                    refreshCatalog = refreshCatalog,
                    refreshListeningStats = testRefreshListeningStatsUseCase(sessions, FakeListeningStatsRepository()),
                    selectLibrary = SelectLibraryUseCase(libraries, settings),
                    settingsSnapshot = settingsSnapshot,
                    snackbar = snackbar,
                    localNetworkPrompt = LocalNetworkPrompt(snackbar, FakeLocalNetworkAccess()),
                ),
        )
    }

    private fun LibraryUiState.shelves(): LibraryShelves = (content as ScreenState.Content).value

    private fun LibraryUiState.books(): List<String> = shelves().audiobooks.flatMap { it.books }.map { it.id }

    private fun book(id: String) =
        Audiobook(
            id = id,
            libraryId = "lib-1",
            title = id,
            author = "Author $id",
            coverUrl = "",
            series = null,
            durationInSeconds = 3_600L,
            hasAudio = true,
        )
}
