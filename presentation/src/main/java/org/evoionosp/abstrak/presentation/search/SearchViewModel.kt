package org.evoionosp.abstrak.presentation.search
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import javax.inject.Named
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.catalog.usecase.CatalogRefreshEvent
import org.evoionosp.abstrak.domain.catalog.usecase.CatalogRefreshStage
import org.evoionosp.abstrak.domain.catalog.usecase.RefreshLibraryCatalogsUseCase
import org.evoionosp.abstrak.domain.library.usecase.ObserveSelectedLibraryUseCase
import org.evoionosp.abstrak.domain.search.SearchQuery
import org.evoionosp.abstrak.domain.search.model.AudiobookSearchResult
import org.evoionosp.abstrak.domain.search.usecase.SearchAudiobooksUseCase
import org.evoionosp.abstrak.presentation.ui.catalog.HomeShelvesSnapshot
import org.evoionosp.abstrak.presentation.ui.model.AudiobookUiModel
import org.evoionosp.abstrak.presentation.ui.model.toUiModel
import org.evoionosp.abstrak.presentation.ui.settings.AppSettingsSnapshot
import timber.log.Timber

data class SearchResultUiModel(
    val audiobook: AudiobookUiModel,
    val libraryName: String?,
)

/** What Search's results area shows. */
sealed interface SearchResults {
    /** A query's results aren't in yet: nothing is drawn, rather than the idle message. */
    data object Loading : SearchResults

    /** Nothing typed: what can be searched for. */
    data object Idle : SearchResults

    data object NoResults : SearchResults

    data class Found(
        val results: List<SearchResultUiModel>,
    ) : SearchResults
}

data class SearchUiState(
    val results: SearchResults = SearchResults.Loading,
    val searchAllLibraries: Boolean? = null,
    val selectedLibraryName: String? = null,
    val isRefreshing: Boolean = false,
)

@HiltViewModel
class SearchViewModel
    @Inject
    constructor(
        private val savedStateHandle: SavedStateHandle,
        searchAudiobooks: SearchAudiobooksUseCase,
        observeSelectedLibrary: ObserveSelectedLibraryUseCase,
        settingsSnapshot: AppSettingsSnapshot,
        homeShelves: HomeShelvesSnapshot,
        private val refreshLibraryCatalogs: RefreshLibraryCatalogsUseCase,
        @param:Named("default") private val defaultDispatcher: CoroutineDispatcher,
    ) : ViewModel() {
        /** What's typed, kept through a restore as the screen's text is, so the first frame knows what it answers. */
        private val query = savedStateHandle.getStateFlow(QUERY_KEY, "")
        private val isRefreshing = MutableStateFlow(false)
        private val searchAllLibraries =
            settingsSnapshot.settings
                .filterNotNull()
                .map { it.searchAllLibraries }
                .distinctUntilChanged()

        /**
         * Starts from what's in memory, so the first frame is the final one: with nothing typed it's idle at once, in the
         * scope the settings and the selected library give; a restored query draws nothing until its results.
         */
        val uiState: StateFlow<SearchUiState> =
            combine(
                searchAudiobooks(query).map { found ->
                    when {
                        found == null -> SearchResults.Idle
                        found.isEmpty() -> SearchResults.NoResults
                        else -> SearchResults.Found(found.map { it.toUiModel() })
                    }
                },
                searchAllLibraries,
                observeSelectedLibrary().map { it?.name }.distinctUntilChanged(),
                isRefreshing,
            ) { results, allLibraries, selectedLibraryName, refreshing ->
                SearchUiState(
                    results = results,
                    searchAllLibraries = allLibraries,
                    selectedLibraryName = selectedLibraryName,
                    isRefreshing = refreshing,
                )
            }.flowOn(defaultDispatcher)
                .stateIn(
                    viewModelScope,
                    SharingStarted.WhileSubscribed(5_000),
                    SearchUiState(
                        results =
                            if (SearchQuery
                                    .parse(
                                        query.value,
                                    ).isBlank
                            ) {
                                SearchResults.Idle
                            } else {
                                SearchResults.Loading
                            },
                        searchAllLibraries = settingsSnapshot.settings.value?.searchAllLibraries,
                        selectedLibraryName = homeShelves.shelves.value?.selectedLibraryName,
                    ),
                )

        init {
            viewModelScope.launch {
                searchAllLibraries.collectLatest { allLibraries ->
                    if (!allLibraries) return@collectLatest
                    try {
                        refreshLibraryCatalogs().collect { event ->
                            when (event) {
                                is CatalogRefreshEvent.Reached -> {
                                    isRefreshing.value = event.stage == CatalogRefreshStage.SELECTED_LIBRARY
                                }

                                is CatalogRefreshEvent.LibraryFailed -> {
                                    Timber.w(event.cause, "Syncing library %s failed", event.libraryId)
                                }
                            }
                        }
                    } finally {
                        isRefreshing.value = false
                    }
                }
            }
        }

        fun onQueryChange(query: String) {
            savedStateHandle[QUERY_KEY] = query
        }
    }

private const val QUERY_KEY = "query"

private fun AudiobookSearchResult.toUiModel(): SearchResultUiModel =
    SearchResultUiModel(audiobook = audiobook.toUiModel(), libraryName = libraryName)
