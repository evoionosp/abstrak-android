package org.evoionosp.abstrak.presentation.search
import android.util.Log
import androidx.lifecycle.SavedStateHandle
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.catalog.usecase.CatalogRefreshEvent
import org.evoionosp.abstrak.domain.catalog.usecase.CatalogRefreshStage
import org.evoionosp.abstrak.domain.catalog.usecase.RefreshLibraryCatalogsUseCase
import org.evoionosp.abstrak.domain.library.model.AudiobookLibrary
import org.evoionosp.abstrak.domain.library.usecase.ObserveSelectedLibraryUseCase
import org.evoionosp.abstrak.domain.search.model.AudiobookSearchResult
import org.evoionosp.abstrak.domain.search.usecase.SearchAudiobooksUseCase
import org.evoionosp.abstrak.domain.settings.AppSettings
import org.evoionosp.abstrak.domain.testing.FakeAppSettingsStore
import org.evoionosp.abstrak.presentation.testing.CapturingTree
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogShelves
import org.evoionosp.abstrak.presentation.ui.catalog.HomeShelvesSnapshot
import org.evoionosp.abstrak.presentation.ui.settings.AppSettingsSnapshot
import org.evoionosp.abstrak.presentation.ui.state.ScreenState
import org.evoionosp.abstrak.presentation.ui.sync.SyncIndicator
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import timber.log.Timber

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val dune =
        Audiobook(
            id = "dune",
            libraryId = "lib-2",
            title = "Dune",
            author = "Frank Herbert",
            coverUrl = "",
            series = null,
            durationInSeconds = 3_600L,
        )
    private val queries = mutableListOf<String>()
    private val searchAudiobooks = mockk<SearchAudiobooksUseCase>()
    private val refreshLibraryCatalogs = mockk<RefreshLibraryCatalogsUseCase>()
    private val selectedLibrary = MutableStateFlow<AudiobookLibrary?>(AudiobookLibrary("lib-1", "Audiobooks", true))

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        every { searchAudiobooks(any()) } answers {
            firstArg<Flow<String>>().map { query ->
                queries += query
                if (query.isBlank()) null else listOf(AudiobookSearchResult(dune, libraryName = "All"))
            }
        }
        every { refreshLibraryCatalogs() } returns emptyFlow()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `with nothing typed, the first state is idle in the scope that the settings and the library in memory give`() =
        runTest {
            val state = viewModel(FakeAppSettingsStore(AppSettings(searchAllLibraries = false))).uiState.value
            assertEquals(SearchResults.Idle, state.results)
            assertEquals(false, state.searchAllLibraries)
            assertEquals("Audiobooks", state.selectedLibraryName)
            assertEquals(emptyList<String>(), queries)
        }

    @Test
    fun `nothing typed is idle, and a query with no match says so`() =
        runTest {
            every { searchAudiobooks(any()) } answers {
                firstArg<Flow<String>>().map { query -> if (query.isBlank()) null else emptyList() }
            }
            val viewModel = subscribedViewModel()
            viewModel.onQueryChange("")
            assertEquals(SearchResults.Idle, viewModel.uiState.value.results)
            viewModel.onQueryChange("zzz")
            assertEquals(SearchResults.NoResults, viewModel.uiState.value.results)
        }

    @Test
    fun `a restored query draws nothing until its results, never idle first`() =
        runTest {
            val viewModel = viewModel(savedQuery = "dune")
            val shown = mutableListOf(viewModel.uiState.value.results)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.uiState.collect { shown += it.results }
            }
            viewModel.onQueryChange("dune")
            assertEquals(listOf(SearchResults.Loading, viewModel.uiState.value.results), shown.distinct())
            assertTrue(viewModel.uiState.value.results is SearchResults.Found)
        }

    @Test
    fun `typing searches and shows each match with its library`() =
        runTest {
            val viewModel = subscribedViewModel()
            viewModel.onQueryChange("dune")
            assertEquals("dune", queries.last())
            val results = (viewModel.uiState.value.results as SearchResults.Found).results
            assertEquals(listOf("Dune"), results.map { it.audiobook.title })
            assertEquals(listOf("All"), results.map { it.libraryName })
            viewModel.onQueryChange("")
            assertEquals(SearchResults.Idle, viewModel.uiState.value.results)
        }

    @Test
    fun `opening search refreshes the catalogs, showing progress until the selected library is done`() =
        runTest {
            val selectedDone = CompletableDeferred<Unit>()
            val othersDone = CompletableDeferred<Unit>()
            every { refreshLibraryCatalogs() } returns
                flow {
                    emit(CatalogRefreshEvent.Reached(CatalogRefreshStage.SELECTED_LIBRARY))
                    selectedDone.await()
                    emit(CatalogRefreshEvent.Reached(CatalogRefreshStage.OTHER_LIBRARIES))
                    othersDone.await()
                }
            val viewModel = subscribedViewModel()
            assertTrue(viewModel.uiState.value.isRefreshing)
            selectedDone.complete(Unit)
            assertFalse(viewModel.uiState.value.isRefreshing)
            othersDone.complete(Unit)
            assertFalse(viewModel.uiState.value.isRefreshing)
            verify(exactly = 1) { refreshLibraryCatalogs() }
        }

    @Test
    fun `a library whose sync threw is logged as a warning with its cause`() =
        runTest {
            val diskFull = IllegalStateException("disk full")
            every { refreshLibraryCatalogs() } returns flowOf(CatalogRefreshEvent.LibraryFailed("lib-1", diskFull))
            val logged = CapturingTree().also(Timber::plant)
            try {
                subscribedViewModel()
                val entry = logged.entries.single()
                assertEquals(Log.WARN, entry.priority)
                assertEquals("Syncing library lib-1 failed", entry.message.lines().first())
                assertSame(diskFull, entry.throwable)
            } finally {
                Timber.uproot(logged)
            }
        }

    @Test
    fun `with the preference off nothing is fetched until it is turned on`() =
        runTest {
            val settings = FakeAppSettingsStore(AppSettings(searchAllLibraries = false))
            val viewModel = subscribedViewModel(settings)
            verify(exactly = 0) { refreshLibraryCatalogs() }
            assertEquals(false, viewModel.uiState.value.searchAllLibraries)
            settings.setSearchAllLibraries(true)
            verify(exactly = 1) { refreshLibraryCatalogs() }
            assertEquals(true, viewModel.uiState.value.searchAllLibraries)
        }

    @Test
    fun `turning the preference off stops the refresh and its indicator`() =
        runTest {
            val settings = FakeAppSettingsStore()
            var stopped = false
            every { refreshLibraryCatalogs() } returns
                flow {
                    emit(CatalogRefreshEvent.Reached(CatalogRefreshStage.SELECTED_LIBRARY))
                    try {
                        awaitCancellation()
                    } finally {
                        stopped = true
                    }
                }
            val viewModel = subscribedViewModel(settings)
            assertTrue(viewModel.uiState.value.isRefreshing)
            settings.setSearchAllLibraries(false)
            assertFalse(viewModel.uiState.value.isRefreshing)
            assertTrue(stopped)
        }

    @Test
    fun `the state names the selected library for the narrower scope`() =
        runTest {
            val viewModel = subscribedViewModel(FakeAppSettingsStore(AppSettings(searchAllLibraries = false)))
            assertEquals("Audiobooks", viewModel.uiState.value.selectedLibraryName)
            selectedLibrary.value = AudiobookLibrary("lib-3", "OSHO", true)
            assertEquals("OSHO", viewModel.uiState.value.selectedLibraryName)
        }

    @Test
    fun `the results mapping runs on the injected default dispatcher`() =
        runTest {
            val viewModel =
                subscribedViewModel(
                    defaultDispatcher = StandardTestDispatcher(testScheduler),
                )
            viewModel.onQueryChange("dune")
            assertFalse(viewModel.uiState.value.results is SearchResults.Found)
            advanceUntilIdle()
            val results = (viewModel.uiState.value.results as SearchResults.Found).results
            assertEquals(listOf("dune"), results.map { it.audiobook.id })
        }

    private fun TestScope.subscribedViewModel(
        settings: FakeAppSettingsStore = FakeAppSettingsStore(),
        defaultDispatcher: CoroutineDispatcher = dispatcher,
    ): SearchViewModel {
        val viewModel = viewModel(settings, defaultDispatcher)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
        return viewModel
    }

    /** As the app makes it: the settings and the shelves already in memory, and the query of a restored screen. */
    private fun TestScope.viewModel(
        settings: FakeAppSettingsStore = FakeAppSettingsStore(),
        defaultDispatcher: CoroutineDispatcher = dispatcher,
        savedQuery: String? = null,
    ): SearchViewModel {
        val observeSelectedLibrary = mockk<ObserveSelectedLibraryUseCase>()
        every { observeSelectedLibrary() } returns selectedLibrary
        val homeShelves = mockk<HomeShelvesSnapshot>()
        every { homeShelves.shelves } returns MutableStateFlow(shelves(selectedLibrary.value?.name))
        val appScope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))
        return SearchViewModel(
            savedStateHandle = SavedStateHandle(savedQuery?.let { mapOf("query" to it) } ?: emptyMap()),
            searchAudiobooks = searchAudiobooks,
            observeSelectedLibrary = observeSelectedLibrary,
            settingsSnapshot = AppSettingsSnapshot(settings, appScope),
            homeShelves = homeShelves,
            refreshLibraryCatalogs = refreshLibraryCatalogs,
            defaultDispatcher = defaultDispatcher,
        )
    }

    private fun shelves(selectedLibraryName: String?) =
        CatalogShelves(
            signInKey = "sign-in",
            libraries = emptyList(),
            selectedLibraryId = "lib-1",
            selectedLibraryName = selectedLibraryName,
            syncIndicator = SyncIndicator.Unknown,
            content = ScreenState.Loading,
        )
}
