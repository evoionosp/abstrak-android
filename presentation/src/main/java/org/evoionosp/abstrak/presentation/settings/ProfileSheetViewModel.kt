package org.evoionosp.abstrak.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.session.usecase.ObserveSessionUseCase
import org.evoionosp.abstrak.domain.settings.AppSettingsStore
import org.evoionosp.abstrak.presentation.ui.catalog.HomeShelvesSnapshot
import org.evoionosp.abstrak.presentation.ui.settings.AppSettingsSnapshot
import org.evoionosp.abstrak.presentation.ui.sync.SyncIndicator

@HiltViewModel
class ProfileSheetViewModel
    @Inject
    constructor(
        observeSession: ObserveSessionUseCase,
        homeShelves: HomeShelvesSnapshot,
        settingsSnapshot: AppSettingsSnapshot,
        private val appSettingsStore: AppSettingsStore,
    ) : ViewModel() {
        /** Read from memory as the view model is made, so the sheet opens with all of it. */
        val uiState: StateFlow<ProfileSheetUiState> =
            combine(observeSession(), homeShelves.shelves, settingsSnapshot.settings) { session, shelves, settings ->
                ProfileSheetUiState(
                    account = session?.let { ProfileUiState(username = it.username, serverUrl = it.baseUrl) },
                    syncIndicator = shelves?.syncIndicator ?: SyncIndicator.Unknown,
                    isOfflineMode = settings?.useOfflineMode == true,
                )
            }.stateIn(viewModelScope, SharingStarted.Eagerly, ProfileSheetUiState())

        fun setOfflineMode(enabled: Boolean) {
            viewModelScope.launch { appSettingsStore.setOfflineMode(enabled) }
        }
    }
