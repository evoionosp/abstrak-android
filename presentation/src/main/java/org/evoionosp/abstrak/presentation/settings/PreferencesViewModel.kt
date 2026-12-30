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
class PreferencesViewModel
    @Inject
    constructor(
        private val appSettingsStore: AppSettingsStore,
        snapshot: AppSettingsSnapshot,
    ) : ViewModel() {
        /** The inline settings, from the app's copy in memory: null only until the app has read them. */
        val uiState: StateFlow<PreferencesUiState?> =
            snapshot.settings
                .filterNotNull()
                .map(::preferencesUiState)
                .stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(5_000),
                    initialValue = snapshot.settings.value?.let(::preferencesUiState),
                )

        /** Saves a setting change; opening a page is the route's to handle. */
        fun onAction(action: PreferencesAction) {
            if (action !is PreferencesAction.SearchAllLibrariesChange) return
            viewModelScope.launch {
                appSettingsStore.setSearchAllLibraries(action.enabled)
            }
        }
    }

private fun preferencesUiState(settings: AppSettings) =
    PreferencesUiState(searchAllLibraries = settings.searchAllLibraries)
