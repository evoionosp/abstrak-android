package org.evoionosp.abstrak.presentation.ui.settings
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import org.evoionosp.abstrak.domain.settings.AppSettings
import org.evoionosp.abstrak.domain.settings.AppSettingsStore

/**
 * The app's settings, read from the device once for the whole app and kept in memory: the theme waits for them at
 * startup, and the first frames of the pages that show settings (the settings pages, Search, Home's offline note) draw
 * them.
 */
@Singleton
class AppSettingsSnapshot
    @Inject
    constructor(
        appSettingsStore: AppSettingsStore,
        @Named("application_scope") scope: CoroutineScope,
    ) {
        /** Null until read. */
        val settings: StateFlow<AppSettings?> = appSettingsStore.settings.stateIn(scope, SharingStarted.Eagerly, null)
    }
