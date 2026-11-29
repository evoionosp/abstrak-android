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
class PreferencesViewModel
    @Inject
    constructor(
        private val appSettingsStore: AppSettingsStore,
    ) : ViewModel() {
        /** The inline settings, or null until the stored ones load. */
        val uiState: StateFlow<PreferencesUiState?> =
            appSettingsStore.settings
                .map { settings -> PreferencesUiState(searchAllLibraries = settings.searchAllLibraries) }
                .stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(5_000),
                    initialValue = null,
                )

        /** Saves a setting change; opening a page is the route's to handle. */
        fun onAction(action: PreferencesAction) {
            if (action !is PreferencesAction.SearchAllLibrariesChange) return
            viewModelScope.launch {
                appSettingsStore.setSearchAllLibraries(action.enabled)
            }
        }
    }
