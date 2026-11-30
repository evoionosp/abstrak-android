package org.evoionosp.abstrak.domain.catalog.usecase
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import org.evoionosp.abstrak.domain.connectivity.ConnectivityObserver

/** While collected, refreshes the home catalog each time the device comes online, app start included. */
class ObserveAndSyncCatalogUseCase
    @Inject
    constructor(
        private val connectivityObserver: ConnectivityObserver,
        private val refreshHomeCatalogUseCase: RefreshHomeCatalogUseCase,
    ) {
        operator fun invoke(): Flow<Unit> =
            connectivityObserver
                .observe()
                .distinctUntilChanged()
                .filter { isConnected -> isConnected }
                .map { refreshHomeCatalogUseCase(force = false) }
                .map {}
    }
