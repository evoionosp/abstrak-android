package org.evoionosp.abstrak.domain.catalog
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.evoionosp.abstrak.domain.catalog.usecase.RefreshHomeCatalogResult

/**
 * This run's home catalog refreshes, for a screen with no library on the device yet to show: whether one is running,
 * and what the last one found, for which sign-in.
 */
@Singleton
class CatalogRefreshTracker
    @Inject
    constructor() {
        private val state = MutableStateFlow(CatalogRefreshes())
        val refreshes: StateFlow<CatalogRefreshes> = state.asStateFlow()

        /** Runs [refresh] for [signInKey], counted as running until it returns, and keeps what it found. */
        suspend fun track(
            signInKey: String,
            refresh: suspend () -> RefreshHomeCatalogResult,
        ): RefreshHomeCatalogResult {
            state.update { it.copy(running = it.running + 1) }
            var finished: FinishedRefresh? = null
            try {
                return refresh().also {
                    if (it !=
                        RefreshHomeCatalogResult.Superseded
                    ) {
                        finished = FinishedRefresh(signInKey, it)
                    }
                }
            } finally {
                state.update { it.copy(running = it.running - 1, last = finished ?: it.last) }
            }
        }
    }

data class CatalogRefreshes(
    val running: Int = 0,
    val last: FinishedRefresh? = null,
) {
    val isRunning: Boolean get() = running > 0

    /** What the last refresh found, if it was for [signInKey]: another sign-in's says nothing about this one. */
    fun lastFor(signInKey: String): RefreshHomeCatalogResult? = last?.takeIf { it.signInKey == signInKey }?.result
}

data class FinishedRefresh(
    val signInKey: String,
    val result: RefreshHomeCatalogResult,
)
