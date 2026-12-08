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
 * Loads again the covers that couldn't load ([CoverReloads]) once the server may be in reach: any answer from it after
 * they failed, a refresh's included, the network coming back (offline mode turned off included), or local network
 * access granted; and, while the app is on screen, a minute out of reach that runs out with no answer. A burst of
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
                        // the answers of a burst, the reloaded covers' own included, are one
                        delay(SETTLE_MILLIS)
                    }
            }
        }

        /**
         * Each minute out of reach that ran out with no answer, while the app is on screen: one that ran out while it
         * wasn't counts once it's back on screen, unless the server is out of reach again by then.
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
