package org.evoionosp.abstrak.presentation.settings
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.settings.AppSettingsStore

@HiltViewModel
class NowPlayingSettingsViewModel
    @Inject
    constructor(
        private val appSettingsStore: AppSettingsStore,
    ) : ViewModel() {
        /** Now Playing's settings, or null until the stored ones load. */
        val uiState: StateFlow<NowPlayingSettingsUiState?> =
            appSettingsStore.settings
                .map { settings ->
                    NowPlayingSettingsUiState(
                        showBookProgress = settings.showNowPlayingBookProgress,
                        useWavySeekBar = settings.useWavySeekBar,
                        skipBackwardSeconds = settings.skipBackwardSeconds,
                        skipForwardSeconds = settings.skipForwardSeconds,
                    )
                }.stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(5_000),
                    initialValue = null,
                )

        fun onAction(action: NowPlayingSettingsAction) {
            viewModelScope.launch {
                with(appSettingsStore) {
                    when (action) {
                        is NowPlayingSettingsAction.BookProgressChange -> setShowNowPlayingBookProgress(action.enabled)
                        is NowPlayingSettingsAction.WavySeekBarChange -> setUseWavySeekBar(action.enabled)
                        is NowPlayingSettingsAction.SkipBackwardChange -> setSkipBackwardSeconds(action.seconds)
                        is NowPlayingSettingsAction.SkipForwardChange -> setSkipForwardSeconds(action.seconds)
                    }
                }
            }
        }
    }
