package org.evoionosp.abstrak.presentation.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.settings.AppSettings
import org.evoionosp.abstrak.domain.settings.AppSettingsStore
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogRefresher
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogShelves
import org.evoionosp.abstrak.presentation.ui.catalog.HomeShelvesSnapshot
import org.evoionosp.abstrak.presentation.ui.settings.AppSettingsSnapshot

@HiltViewModel
class LibraryViewModel
    @Inject
    constructor(
        homeShelves: HomeShelvesSnapshot,
        settingsSnapshot: AppSettingsSnapshot,
        private val appSettingsStore: AppSettingsStore,
        private val catalogRefresher: CatalogRefresher,
    ) : ViewModel() {
        // from the books and the settings in memory, so the first frame shows the library as it was last arranged
        private val _uiState =
            MutableStateFlow(
                LibraryUiState().following(settingsSnapshot.settings.value).showing(homeShelves.shelves.value),
            )
        val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()
        val sessionExpired: Flow<Unit> = catalogRefresher.sessionExpired

        init {
            viewModelScope.launch {
                // signed out, the screen is on its way out: what it shows stays until then
                homeShelves.shelves.filterNotNull().collect { shelves -> _uiState.update { it.showing(shelves) } }
            }
            viewModelScope.launch {
                settingsSnapshot.settings.collect { settings -> _uiState.update { it.following(settings) } }
            }
            viewModelScope.launch {
                catalogRefresher.isRefreshing.collect { refreshing ->
                    _uiState.update { it.copy(isRefreshing = refreshing) }
                }
            }
        }

        private fun LibraryUiState.following(settings: AppSettings?): LibraryUiState =
            if (settings == null) {
                this
            } else {
                copy(libraryView = settings.libraryView, isOfflineMode = settings.useOfflineMode)
            }

        /** One state per library, so a switch never shows the new library's name over the last one's books. */
        private fun LibraryUiState.showing(shelves: CatalogShelves?): LibraryUiState =
            if (shelves == null) {
                this
            } else {
                copy(
                    libraries = shelves.libraries,
                    selectedLibraryId = shelves.selectedLibraryId,
                    selectedLibraryName = shelves.selectedLibraryName,
                    syncIndicator = shelves.syncIndicator,
                    content = shelves.content,
                )
            }

        fun onLibrarySelected(libraryId: String) {
            if (_uiState.value.selectedLibraryId == libraryId) return
            viewModelScope.launch { catalogRefresher.switchTo(libraryId) }
        }

        /** Pull to refresh. */
        fun refresh() {
            viewModelScope.launch { catalogRefresher.refresh() }
        }

        /** Back in the app. */
        fun refreshSilently() {
            viewModelScope.launch { catalogRefresher.refreshIfDue() }
        }

        fun changeLibraryView(action: LibraryViewAction) {
            val libraryId = _uiState.value.selectedLibraryId
            viewModelScope.launch {
                appSettingsStore.updateLibraryView { view ->
                    when (action) {
                        is LibraryViewAction.ShowAsList -> {
                            view.copy(asList = action.enabled)
                        }

                        is LibraryViewAction.HideFinished -> {
                            view.copy(
                                finishedHiddenIn = libraryId.takeIf { action.enabled },
                            )
                        }

                        is LibraryViewAction.GroupBySeries -> {
                            view.copy(groupBySeries = action.enabled)
                        }

                        is LibraryViewAction.SortBy -> {
                            view.copy(sort = view.sort.choosing(action.by))
                        }
                    }
                }
            }
        }
    }
