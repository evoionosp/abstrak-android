package org.evoionosp.abstrak.diagnostics
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import org.evoionosp.abstrak.data.connectivity.OfflineAwareConnectivityObserver
import org.evoionosp.abstrak.domain.connectivity.ConnectivityObserver
import org.evoionosp.abstrak.domain.settings.AppSettingsStore
import timber.log.Timber

/**
 * Breadcrumbs of the app's own state: coming to the foreground or going to the background, the device's network
 * going online or offline, and offline mode turning on or off. Each gives its state when it starts, then each change.
 */
@Singleton
class AppStateLog
    @Inject
    constructor(
        @param:Named(OfflineAwareConnectivityObserver.DEVICE_NETWORK) private val deviceNetwork: ConnectivityObserver,
        private val appSettingsStore: AppSettingsStore,
        @param:Named("application_scope") private val scope: CoroutineScope,
    ) {
        private var started = false

        fun start(processLifecycle: Lifecycle = ProcessLifecycleOwner.get().lifecycle) {
            if (started) return
            started = true
            processLifecycle.addObserver(
                object : DefaultLifecycleObserver {
                    override fun onStart(owner: LifecycleOwner) {
                        Timber.i("App in the foreground")
                    }

                    override fun onStop(owner: LifecycleOwner) {
                        Timber.i("App in the background")
                    }
                },
            )
            deviceNetwork
                .observe()
                .distinctUntilChanged()
                .onEach { online -> Timber.i("Network %s", if (online) "online" else "offline") }
                .launchIn(scope)
            appSettingsStore.settings
                .map { it.useOfflineMode }
                .distinctUntilChanged()
                .onEach { on -> Timber.i("Offline mode %s", if (on) "on" else "off") }
                .launchIn(scope)
        }
    }
