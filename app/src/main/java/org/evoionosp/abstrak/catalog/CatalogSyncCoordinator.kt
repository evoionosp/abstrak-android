package org.evoionosp.abstrak.catalog
import android.os.Process
import android.os.SystemClock
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.withIndex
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

        fun start(
            processLifecycle: Lifecycle = ProcessLifecycleOwner.get().lifecycle,
            processAgeMillis: () -> Long = { SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime() },
        ) {
            if (started) return
            started = true
            scope.launch {
                val backInForeground = processLifecycle.backInForeground(processAgeMillis)
                observeAndSyncCatalogUseCase(backInForeground = backInForeground).collect()
            }
        }
    }

/**
 * Each time the app comes back to the foreground. Its first time there is the app's own start, which the start's own
 * refresh covers, only when it comes as the process starts; a process Android started in the background (to send
 * queued progress, for a download or a headset's Play) comes to the foreground later, as a return. [processAgeMillis]
 * is how long ago the process started, the time the device slept included.
 */
internal fun Lifecycle.backInForeground(processAgeMillis: () -> Long): Flow<Unit> =
    currentStateFlow
        .map { it.isAtLeast(Lifecycle.State.STARTED) }
        .distinctUntilChanged()
        .filter { it }
        .withIndex()
        .filter { (index, _) -> index > 0 || processAgeMillis() > APP_START_MILLIS }
        .map {}

/** How soon after the process starts its first time in the foreground is the app's own start. */
private const val APP_START_MILLIS = 10_000L
