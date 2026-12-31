package org.evoionosp.abstrak.presentation.home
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
import org.evoionosp.abstrak.domain.session.usecase.ObserveSessionUseCase
import org.evoionosp.abstrak.playback.PlaybackConnection
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogRefresher
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogShelves
import org.evoionosp.abstrak.presentation.ui.catalog.HomeShelvesSnapshot
import org.evoionosp.abstrak.presentation.ui.model.AudiobookUiModel
import org.evoionosp.abstrak.presentation.ui.model.toDomain
import org.evoionosp.abstrak.presentation.ui.settings.AppSettingsSnapshot
import org.evoionosp.abstrak.presentation.ui.state.contentOrNull
import org.evoionosp.abstrak.presentation.ui.stats.ListeningSnapshot

@HiltViewModel
class HomeViewModel
    @Inject
    constructor(
        observeSession: ObserveSessionUseCase,
        homeShelves: HomeShelvesSnapshot,
        listening: ListeningSnapshot,
        settingsSnapshot: AppSettingsSnapshot,
        private val catalogRefresher: CatalogRefresher,
        private val playbackConnection: PlaybackConnection,
    ) : ViewModel() {
        // from the shelves and the listening the splash waited for, so the first frame shows them, not placeholders, and
        // from the settings in memory, so offline mode's note is there from the first frame too
        private val _uiState =
            MutableStateFlow(
                HomeUiState(
                    listening = listening.history.value.contentOrNull(),
                    isOfflineMode = settingsSnapshot.settings.value?.useOfflineMode == true,
                ).showing(homeShelves.shelves.value),
            )
        val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()
        val sessionExpired: Flow<Unit> = catalogRefresher.sessionExpired

        init {
            viewModelScope.launch {
                observeSession().collect { session ->
                    _uiState.update { it.copy(username = firstNameOf(session?.username.orEmpty())) }
                }
            }
            viewModelScope.launch {
                // signed out, the screen is on its way out: what it shows stays until then
                homeShelves.shelves.filterNotNull().collect { shelves -> _uiState.update { it.showing(shelves) } }
            }
            viewModelScope.launch {
                listening.history.collect { read -> _uiState.update { it.copy(listening = read.contentOrNull()) } }
            }
            viewModelScope.launch {
                settingsSnapshot.settings.filterNotNull().collect { settings ->
                    _uiState.update { it.copy(isOfflineMode = settings.useOfflineMode) }
                }
            }
            viewModelScope.launch {
                catalogRefresher.isRefreshing.collect { refreshing ->
                    _uiState.update { it.copy(isRefreshing = refreshing) }
                }
            }
        }

        private fun firstNameOf(username: String): String =
            username.substringBefore(" ").substringBefore("@").ifBlank { username }

        /** One state per library, so a switch never shows the new library's name over the last one's books. */
        private fun HomeUiState.showing(shelves: CatalogShelves?): HomeUiState =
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

        fun playAudiobook(audiobook: AudiobookUiModel) {
            val playing = playbackConnection.playbackState.value.audiobook
            if (playing?.id == audiobook.id) {
                playbackConnection.play()
            } else {
                playbackConnection.playAudiobook(audiobook.toDomain())
            }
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
    }
