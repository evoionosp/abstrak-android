package org.evoionosp.abstrak.catalog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.catalog.usecase.ObserveAndSyncCatalogUseCase

@Singleton
class CatalogSyncCoordinator
    @Inject
    constructor(
        @param:Named("application_scope") private val scope: CoroutineScope,
        private val observeAndSyncCatalogUseCase: ObserveAndSyncCatalogUseCase,
    ) {
        private var started = false

        fun start(processLifecycle: Lifecycle = ProcessLifecycleOwner.get().lifecycle) {
            if (started) return
            started = true
            scope.launch {
                observeAndSyncCatalogUseCase(backInForeground = processLifecycle.backInForeground()).collect()
            }
        }
    }

/** Each time the app comes back to the foreground: not its first start, which the start's own refresh covers. */
internal fun Lifecycle.backInForeground(): Flow<Unit> =
    currentStateFlow
        .map { it.isAtLeast(Lifecycle.State.STARTED) }
        .distinctUntilChanged()
        .filter { it }
        .drop(1)
        .map {}
