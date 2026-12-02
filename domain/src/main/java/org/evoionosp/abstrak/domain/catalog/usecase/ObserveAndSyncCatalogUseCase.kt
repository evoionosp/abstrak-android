package org.evoionosp.abstrak.domain.catalog.usecase
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import org.evoionosp.abstrak.domain.connectivity.ConnectivityObserver
import org.evoionosp.abstrak.domain.server.localnetwork.LocalNetworkAccess
import org.evoionosp.abstrak.domain.session.SessionStore

/**
 * While collected, refreshes the home catalog each time the device comes online, at each sign-in while online, app
 * start included, and when local network access is granted, which a server on the local network waited for. A library
 * that never synced gets its first sync here, in the background: nothing waits for it.
 */
class ObserveAndSyncCatalogUseCase
    @Inject
    constructor(
        private val connectivityObserver: ConnectivityObserver,
        private val sessionStore: SessionStore,
        private val refreshHomeCatalogUseCase: RefreshHomeCatalogUseCase,
        private val localNetworkAccess: LocalNetworkAccess,
    ) {
        operator fun invoke(): Flow<Unit> =
            combine(
                connectivityObserver.observe().distinctUntilChanged(),
                sessionStore.session.map { it?.signInKey }.distinctUntilChanged(),
                localNetworkAccess.granted,
                ::Triple,
            ).distinctUntilChanged()
                .filter { (isConnected, signInKey, _) -> isConnected && signInKey != null }
                .map { refreshHomeCatalogUseCase(force = false) }
                .map {}
    }
