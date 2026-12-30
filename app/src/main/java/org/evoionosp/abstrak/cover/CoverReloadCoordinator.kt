package org.evoionosp.abstrak.cover
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.connectivity.ConnectivityObserver
import org.evoionosp.abstrak.domain.server.ServerReachability
import org.evoionosp.abstrak.domain.server.localnetwork.LocalNetworkAccess
import org.evoionosp.abstrak.presentation.ui.image.CoverReloads

/**
 * Loads again the covers that couldn't load ([CoverReloads]) on a non-cover answer, a cover that finishes and
 * confirms the server is back in reach, the network coming back (offline mode turned off included), or local network
 * access granted; and, while the app is on screen, the outage's retry deadline if none of those came. A burst of
 * them reloads the covers once.
 */
@Singleton
class CoverReloadCoordinator
    @Inject
    constructor(
        private val reloads: CoverReloads,
        private val reachability: ServerReachability,
        private val connectivityObserver: ConnectivityObserver,
        private val localNetworkAccess: LocalNetworkAccess,
        @param:Named("application_scope") private val applicationScope: CoroutineScope,
        @param:Named("main") private val mainDispatcher: CoroutineDispatcher,
    ) {
        fun start(processLifecycle: Lifecycle = ProcessLifecycleOwner.get().lifecycle) {
            applicationScope.launch(mainDispatcher) {
                merge(
                    reachability.answers,
                    lapsesOnScreen(processLifecycle),
                    connectivityObserver
                        .observe()
                        .distinctUntilChanged()
                        .drop(1)
                        .filter { it }
                        .map { },
                    localNetworkAccess.granted
                        .drop(1)
                        .filter { it }
                        .map { },
                ).conflate()
                    .collect {
                        reloads.reloadFailed()
                        // the answers of a burst are one
                        delay(SETTLE_MILLIS)
                    }
            }
        }

        /**
         * An outage's cover retry deadline, while the app is on screen: one that passed while it wasn't counts once
         * it's back on screen, unless the server is out of reach again by then.
         */
        private fun lapsesOnScreen(lifecycle: Lifecycle): Flow<Unit> =
            channelFlow {
                val state = lifecycle.currentStateFlow
                var owed = false
                launch {
                    reachability.outOfReachLapsed.collect {
                        if (state.value.isAtLeast(Lifecycle.State.STARTED)) send(Unit) else owed = true
                    }
                }
                state
                    .map { it.isAtLeast(Lifecycle.State.STARTED) }
                    .distinctUntilChanged()
                    .filter { it && owed }
                    .collect {
                        owed = false
                        if (!reachability.isUnreachable()) send(Unit)
                    }
            }

        private companion object {
            const val SETTLE_MILLIS = 2_000L
        }
    }
