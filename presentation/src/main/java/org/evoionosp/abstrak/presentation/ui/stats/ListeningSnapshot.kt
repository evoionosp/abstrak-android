package org.evoionosp.abstrak.presentation.ui.stats

import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import org.evoionosp.abstrak.domain.stats.model.ListeningHistory
import org.evoionosp.abstrak.domain.stats.repository.ListeningStatsRepository
import org.evoionosp.abstrak.presentation.ui.state.ScreenState

/**
 * The account's listening, read from the device once for the whole app and kept in memory: the splash waits for it, so
 * Home's card has it on the first frame, as does the page the card opens.
 */
@Singleton
class ListeningSnapshot
    @Inject
    constructor(
        repository: ListeningStatsRepository,
        @Named("application_scope") scope: CoroutineScope,
    ) {
        /** Loading until read, and Empty while the device has no answer of the server's. */
        val history: StateFlow<ScreenState<ListeningHistory>> =
            repository
                .observeHistory()
                .map { if (it == null) ScreenState.Empty else ScreenState.Content(it) }
                .stateIn(scope, SharingStarted.Eagerly, initialValue = ScreenState.Loading)
    }
