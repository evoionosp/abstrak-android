package org.evoionosp.abstrak.presentation.home
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveContinueListeningUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveHomeAudiobooksUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveLibrarySyncStatusUseCase
import org.evoionosp.abstrak.domain.catalog.usecase.RefreshHomeCatalogResult
import org.evoionosp.abstrak.domain.catalog.usecase.RefreshHomeCatalogUseCase
import org.evoionosp.abstrak.domain.library.model.AudiobookLibrary
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.library.model.SyncStatus
import org.evoionosp.abstrak.domain.library.usecase.ObserveLibrariesUseCase
import org.evoionosp.abstrak.domain.library.usecase.ObserveSelectedLibraryUseCase
import org.evoionosp.abstrak.domain.library.usecase.SelectLibraryUseCase
import org.evoionosp.abstrak.domain.session.usecase.ObserveSessionUseCase
import org.evoionosp.abstrak.domain.settings.AppSettingsStore
import org.evoionosp.abstrak.playback.PlaybackConnection
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.evoionosp.abstrak.presentation.ui.model.AudiobookUiModel
import org.evoionosp.abstrak.presentation.ui.model.toDomain
import org.evoionosp.abstrak.presentation.ui.model.toUiModel

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel
    @Inject
    constructor(
        private val observeSessionUseCase: ObserveSessionUseCase,
        private val observeLibrariesUseCase: ObserveLibrariesUseCase,
        private val observeSelectedLibraryUseCase: ObserveSelectedLibraryUseCase,
        private val observeHomeAudiobooksUseCase: ObserveHomeAudiobooksUseCase,
        private val observeContinueListeningUseCase: ObserveContinueListeningUseCase,
        private val observeLibrarySyncStatusUseCase: ObserveLibrarySyncStatusUseCase,
        private val refreshHomeCatalogUseCase: RefreshHomeCatalogUseCase,
        private val selectLibraryUseCase: SelectLibraryUseCase,
        private val appSettingsStore: AppSettingsStore,
        private val playbackConnection: PlaybackConnection,
        private val snackbar: SnackbarController,
    ) : ViewModel() {
        private val _uiState = MutableStateFlow(HomeUiState())
        val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()
        private val _events = MutableSharedFlow<HomeUiEvent>(extraBufferCapacity = 1)
        val events: SharedFlow<HomeUiEvent> = _events.asSharedFlow()

        init {
            viewModelScope.launch {
                observeSessionUseCase().collect { session ->
                    val username = session?.username ?: ""
                    val firstName =
                        username
                            .substringBefore(
                                " ",
                            ).substringBefore("@")
                            .ifBlank { username }
                    _uiState.update { it.copy(username = firstName) }
                }
            }
            viewModelScope.launch {
                observeLibrariesUseCase().collect { libraries ->
                    _uiState.update {
                        it.copy(
                            libraries =
                                libraries.map { lib ->
                                    lib.toUiModel()
                                },
                        )
                    }
                }
            }
            viewModelScope.launch {
                // One state per library: its name, books, Continue Listening and sync status arrive
                // together, so a switch never shows the new library's name over the last one's books.
                observeSelectedLibraryUseCase()
                    .distinctUntilChanged()
                    .flatMapLatest { library ->
                        if (library == null) {
                            flowOf(LibraryContent())
                        } else {
                            combine(
                                observeHomeAudiobooksUseCase(library.id),
                                observeContinueListeningUseCase(library.id),
                                observeLibrarySyncStatusUseCase(library.id),
                            ) { books, continueListening, syncStatus ->
                                libraryContent(library, books, continueListening, syncStatus)
                            }
                        }
                    }.collect { content -> _uiState.update { it.showing(content) } }
            }
            viewModelScope.launch {
                appSettingsStore.settings
                    .map { it.useOfflineMode }
                    .distinctUntilChanged()
                    .collect { isOfflineMode -> _uiState.update { it.copy(isOfflineMode = isOfflineMode) } }
            }
        }

        /** What Home and Library show of the selected library, all of it from that one library. */
        private data class LibraryContent(
            val libraryId: String? = null,
            val libraryName: String? = null,
            val audiobooks: List<AudiobookUiModel> = emptyList(),
            val ebooks: List<AudiobookUiModel> = emptyList(),
            val recentlyAdded: List<AudiobookUiModel> = emptyList(),
            val discover: List<AudiobookUiModel> = emptyList(),
            val authorCount: Int = 0,
            val durationHours: Double = 0.0,
            val continueListening: List<AudiobookUiModel> = emptyList(),
            val syncStatus: SyncStatus = SyncStatus.Idle,
        )

        private fun libraryContent(
            library: AudiobookLibrary,
            books: List<Audiobook>,
            continueListening: List<Audiobook>,
            syncStatus: SyncStatus,
        ): LibraryContent {
            val uiModels = books.map { it.toUiModel() }
            val (withAudio, ebooks) = uiModels.partition { it.hasAudio }
            return LibraryContent(
                libraryId = library.id,
                libraryName = library.name,
                audiobooks = withAudio,
                ebooks = ebooks,
                recentlyAdded = uiModels.take(12),
                discover =
                    uiModels
                        .sortedBy { it.title.lowercase() }
                        .filterIndexed { index, _ -> index % 2 == 0 }
                        .take(12),
                authorCount = uiModels.flatMap { it.authorNames }.distinct().size,
                durationHours = uiModels.sumOf { it.durationInSeconds ?: 0L } / 3600.0,
                continueListening = continueListening.map { it.toUiModel() },
                syncStatus = syncStatus,
            )
        }

        private fun HomeUiState.showing(content: LibraryContent): HomeUiState =
            copy(
                selectedLibraryId = content.libraryId,
                selectedLibraryName = content.libraryName,
                audiobooks = content.audiobooks,
                ebooks = content.ebooks,
                recentlyAdded = content.recentlyAdded,
                discover = content.discover,
                authorCount = content.authorCount,
                durationHours = content.durationHours,
                continueListening = content.continueListening,
                syncStatus = content.syncStatus,
            )

        fun playAudiobook(audiobook: AudiobookUiModel) {
            if (playbackConnection.playbackState.value.audiobook
                    ?.id == audiobook.id
            ) {
                playbackConnection.play()
            } else {
                playbackConnection.playAudiobook(audiobook.toDomain())
            }
        }

        /** Switches library; its books sync if the daily library sync is due for it. */
        fun onLibrarySelected(libraryId: String) {
            if (_uiState.value.selectedLibraryId == libraryId) return
            viewModelScope.launch {
                when (selectLibraryUseCase(libraryId)) {
                    is DomainResult.Success -> {
                        if (refreshHomeCatalogUseCase(force = false) is RefreshHomeCatalogResult.SessionExpired) {
                            expireSession()
                        }
                    }

                    is DomainResult.Failure -> {
                        snackbar.error(R.string.error_home_library_select)
                    }
                }
            }
        }

        /** Pull to refresh: syncs the library now, whenever it last synced. */
        fun refresh() {
            if (_uiState.value.isOfflineMode) {
                snackbar.warning(R.string.library_sync_offline_mode_on)
                return
            }
            performRefresh(silent = false)
        }

        /** Back in the app: syncs the library only if the daily sync is due. */
        fun refreshSilently() {
            performRefresh(silent = true)
        }

        fun setOfflineMode(enabled: Boolean) {
            viewModelScope.launch {
                appSettingsStore.setOfflineMode(enabled)
            }
        }

        private fun performRefresh(silent: Boolean) {
            viewModelScope.launch {
                if (!silent) {
                    _uiState.update { it.copy(isRefreshing = true) }
                }
                when (val result = refreshHomeCatalogUseCase(force = !silent)) {
                    is RefreshHomeCatalogResult.Success -> {
                    }

                    is RefreshHomeCatalogResult.SessionExpired -> {
                        stopRefreshing(silent)
                        expireSession()
                        return@launch
                    }

                    is RefreshHomeCatalogResult.Failure -> {
                        if (!silent) {
                            showRefreshFailure(result.error)
                        }
                    }
                }
                stopRefreshing(silent)
            }
        }

        private fun stopRefreshing(silent: Boolean) {
            if (!silent) {
                _uiState.update { it.copy(isRefreshing = false) }
            }
        }

        private fun showRefreshFailure(error: CatalogError) {
            when (error) {
                CatalogError.CONNECTIVITY_UNAVAILABLE -> snackbar.warning(R.string.catalog_offline)
                CatalogError.NO_AUDIOBOOK_LIBRARIES -> snackbar.warning(R.string.home_no_libraries)
                else -> snackbar.error(toMessageRes(error))
            }
        }

        /**
         * The server ended the session, which is already signed out: back to sign-in. Nothing on the
         * device is removed, so the same account finds its downloads and unsent progress when it
         * signs back in (a different account's sign-in clears them).
         */
        private fun expireSession() {
            snackbar.warning(R.string.error_session_expired)
            _events.tryEmit(HomeUiEvent.SessionExpired)
        }

        private fun toMessageRes(error: CatalogError): Int =
            when (error) {
                CatalogError.AUTH -> R.string.error_server_denied
                CatalogError.NETWORK -> R.string.error_network
                CatalogError.CONNECTIVITY_UNAVAILABLE -> R.string.error_network
                CatalogError.NO_AUDIOBOOK_LIBRARIES -> R.string.home_no_libraries
                CatalogError.NOT_FOUND -> R.string.error_home_library_select
                CatalogError.UNKNOWN -> R.string.error_unknown
            }
    }
