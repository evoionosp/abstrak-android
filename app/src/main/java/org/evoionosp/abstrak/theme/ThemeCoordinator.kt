package org.evoionosp.abstrak.theme

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.settings.AppSettingsStore
import org.evoionosp.abstrak.presentation.designsystem.theme.ColorPalette
import org.evoionosp.abstrak.presentation.designsystem.theme.ContrastLevel
import org.evoionosp.abstrak.presentation.designsystem.theme.ThemePreference
import org.evoionosp.abstrak.presentation.designsystem.theme.applyAppNightMode
import timber.log.Timber

/** What the theme needs outside the UI: the system's night mode for the splash screen, and its colors ahead of time. */
@Singleton
class ThemeCoordinator
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val appSettingsStore: AppSettingsStore,
        @param:Named("application_scope") private val scope: CoroutineScope,
    ) {
        fun start() {
            followThemePreferenceWithNightMode()
            scope.launch { prepareColorSchemes() }
        }

        /** Keeps the system's per-app night mode in step with the theme, so the splash screen matches it. */
        private fun followThemePreferenceWithNightMode() {
            appSettingsStore.settings
                .map { ThemePreference.fromName(it.themePreference) }
                .distinctUntilChanged()
                .onEach { applyAppNightMode(context, it) }
                .catch { Timber.w(it, "Could not follow the theme preference with the night mode") }
                .launchIn(scope)
        }

        /** Generates the stored palette's schemes off the main thread, so the first frame finds them ready. */
        private suspend fun prepareColorSchemes() {
            try {
                val settings = appSettingsStore.settings.first()
                ColorPalette.fromName(settings.colorPalette).prepare(
                    contrastLevel = ContrastLevel.fromName(settings.contrastLevel),
                    isAmoled = settings.useMoonlessNight,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Could not prepare the color schemes ahead of time")
            }
        }
    }
