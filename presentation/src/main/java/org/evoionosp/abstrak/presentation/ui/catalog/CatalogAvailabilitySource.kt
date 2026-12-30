package org.evoionosp.abstrak.presentation.ui.catalog
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import org.evoionosp.abstrak.domain.connectivity.ConnectivityObserver
import org.evoionosp.abstrak.domain.settings.AppSettingsStore
import org.evoionosp.abstrak.presentation.ui.download.DownloadedBooksSnapshot

/**
 * Whether the app is online and which books are downloaded, for the whole app: the splash waits for it, so the first
 * screen grays out exactly the books that can't play. [CatalogAvailability.Unknown] until read.
 */
@Singleton
class CatalogAvailabilitySource
    @Inject
    constructor(
        connectivityObserver: ConnectivityObserver,
        appSettingsStore: AppSettingsStore,
        downloadedBooks: DownloadedBooksSnapshot,
        @Named("application_scope") scope: CoroutineScope,
    ) {
        val availability: StateFlow<CatalogAvailability> =
            combine(
                connectivityObserver.observe(),
                appSettingsStore.settings.map { it.useOfflineMode }.distinctUntilChanged(),
                downloadedBooks.books
                    .filterNotNull()
                    .map { books ->
                        books.filter { it.summary.completedTracks > 0 }.mapTo(HashSet()) { it.audiobook.id }
                    }.distinctUntilChanged(),
            ) { isOnline, isOfflineMode, downloadedBookIds ->
                CatalogAvailability(
                    isOnline = isOnline,
                    isOfflineMode = isOfflineMode,
                    downloadedBookIds = downloadedBookIds,
                )
            }.stateIn(scope, SharingStarted.WhileSubscribed(5_000), CatalogAvailability.Unknown)
    }
