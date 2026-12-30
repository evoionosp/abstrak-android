package org.evoionosp.abstrak.presentation.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.stats.model.ListeningHistory
import org.evoionosp.abstrak.domain.stats.usecase.RefreshListeningStatsUseCase
import org.evoionosp.abstrak.presentation.ui.state.contentOrNull
import org.evoionosp.abstrak.presentation.ui.stats.ListeningSnapshot

/** The device's copy of the user's listening, there from the first frame, read anew from the server as the page opens. */
@HiltViewModel
class StatsViewModel
    @Inject
    constructor(
        snapshot: ListeningSnapshot,
        private val refreshListeningStats: RefreshListeningStatsUseCase,
    ) : ViewModel() {
        /** Null while the device has none. */
        val history: StateFlow<ListeningHistory?> =
            snapshot.history
                .map { it.contentOrNull() }
                .stateIn(viewModelScope, SharingStarted.Eagerly, snapshot.history.value.contentOrNull())

        init {
            refresh(force = true)
        }

        /** Back in the app. */
        fun onForeground() = refresh(force = false)

        private fun refresh(force: Boolean) {
            viewModelScope.launch { refreshListeningStats(force) }
        }
    }
