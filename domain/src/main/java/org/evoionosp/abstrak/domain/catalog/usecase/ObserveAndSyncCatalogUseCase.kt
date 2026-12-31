package org.evoionosp.abstrak.domain.catalog.usecase
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.runningFold
import org.evoionosp.abstrak.domain.connectivity.ConnectivityObserver
import org.evoionosp.abstrak.domain.server.localnetwork.LocalNetworkAccess
import org.evoionosp.abstrak.domain.session.SessionStore
import org.evoionosp.abstrak.domain.stats.usecase.RefreshListeningStatsUseCase

/**
 * While collected, refreshes the home catalog, then the listening stats, each time the device comes online, at each
 * sign-in while online, app start included, when local network access is granted, which a server on the local network
 * waited for, and each time the app comes back to the foreground ([backInForeground]), whatever screen it comes back on,
 * so it shows the listening other devices did meanwhile. A library that never synced gets its first sync here, in the
 * background: nothing waits for it.
 */
class ObserveAndSyncCatalogUseCase
    @Inject
    constructor(
        private val connectivityObserver: ConnectivityObserver,
        private val sessionStore: SessionStore,
        private val refreshHomeCatalogUseCase: RefreshHomeCatalogUseCase,
        private val refreshListeningStatsUseCase: RefreshListeningStatsUseCase,
        private val localNetworkAccess: LocalNetworkAccess,
    ) {
        @OptIn(ExperimentalCoroutinesApi::class)
        operator fun invoke(backInForeground: Flow<Unit> = emptyFlow()): Flow<Unit> =
            combine(
                connectivityObserver.observe().distinctUntilChanged(),
                sessionStore.session.map { it?.signInKey }.distinctUntilChanged(),
                localNetworkAccess.granted,
                backInForeground.runningFold(0) { comebacks, _ -> comebacks + 1 },
                ::Trigger,
            ).distinctUntilChanged()
                .filter { it.isConnected && it.signInKey != null }
                .map { refreshHomeCatalogUseCase(force = false) }
                // the next refresh of the catalog doesn't wait for these
                .mapLatest { refreshListeningStatsUseCase(force = false) }
                .map {}

        /** What a refresh follows: the network, the sign-in, local network access and the times the app came back. */
        private data class Trigger(
            val isConnected: Boolean,
            val signInKey: String?,
            val localNetworkGranted: Boolean,
            val comebacks: Int,
        )
    }
