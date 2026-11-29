package org.evoionosp.abstrak.presentation.ui.catalog
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import org.evoionosp.abstrak.domain.connectivity.ConnectivityObserver
import org.evoionosp.abstrak.domain.download.usecase.ObserveDownloadedBooksUseCase
import org.evoionosp.abstrak.domain.settings.AppSettingsStore

/** Feeds [LocalCatalogAvailability]: whether the app is online, and which books are downloaded. */
@HiltViewModel
class CatalogAvailabilityViewModel
    @Inject
    constructor(
        connectivityObserver: ConnectivityObserver,
        appSettingsStore: AppSettingsStore,
        observeDownloadedBooksUseCase: ObserveDownloadedBooksUseCase,
    ) : ViewModel() {
        val availability: StateFlow<CatalogAvailability> =
            combine(
                connectivityObserver.observe(),
                appSettingsStore.settings.map { it.useOfflineMode }.distinctUntilChanged(),
                observeDownloadedBooksUseCase()
                    .map { books ->
                        books.filter { it.summary.completedTracks > 0 }.mapTo(HashSet()) { it.audiobook.id }
                    }.distinctUntilChanged(),
            ) { isOnline, isOfflineMode, downloadedBookIds ->
                CatalogAvailability(
                    isOnline = isOnline,
                    isOfflineMode = isOfflineMode,
                    downloadedBookIds = downloadedBookIds,
                )
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = CatalogAvailability(),
            )
    }
