package org.evoionosp.abstrak.presentation.settings
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.settings.AppSettings
import org.evoionosp.abstrak.domain.settings.AppSettingsStore
import org.evoionosp.abstrak.presentation.ui.settings.AppSettingsSnapshot

@HiltViewModel
class NowPlayingSettingsViewModel
    @Inject
    constructor(
        private val appSettingsStore: AppSettingsStore,
        snapshot: AppSettingsSnapshot,
    ) : ViewModel() {
        /** Now Playing's settings, from the app's copy in memory: null only until the app has read them. */
        val uiState: StateFlow<NowPlayingSettingsUiState?> =
            snapshot.settings
                .filterNotNull()
                .map(::nowPlayingSettingsUiState)
                .stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(5_000),
                    initialValue = snapshot.settings.value?.let(::nowPlayingSettingsUiState),
                )

        fun onAction(action: NowPlayingSettingsAction) {
            viewModelScope.launch {
                with(appSettingsStore) {
                    when (action) {
                        is NowPlayingSettingsAction.SkipBackwardChange -> setSkipBackwardSeconds(action.seconds)
                        is NowPlayingSettingsAction.SkipForwardChange -> setSkipForwardSeconds(action.seconds)
                        is NowPlayingSettingsAction.SkipChaptersChange -> setMediaButtonsSkipChapters(action.enabled)
                    }
                }
            }
        }
    }

private fun nowPlayingSettingsUiState(settings: AppSettings) =
    NowPlayingSettingsUiState(
        skipBackwardSeconds = settings.skipBackwardSeconds,
        skipForwardSeconds = settings.skipForwardSeconds,
        mediaButtonsSkipChapters = settings.mediaButtonsSkipChapters,
    )
