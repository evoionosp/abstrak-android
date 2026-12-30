package org.evoionosp.abstrak
import android.app.Application
import android.content.Context
import android.content.pm.ApplicationInfo
import coil.ImageLoader
import coil.ImageLoaderFactory
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import javax.inject.Named
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.appicon.AppIconCoordinator
import org.evoionosp.abstrak.catalog.CatalogSyncCoordinator
import org.evoionosp.abstrak.cover.CoverReloadCoordinator
import org.evoionosp.abstrak.data.connectivity.OfflineModeState
import org.evoionosp.abstrak.data.diagnostics.AppExitRecorder
import org.evoionosp.abstrak.data.diagnostics.CrashRecorder
import org.evoionosp.abstrak.data.diagnostics.DiagnosticsFileTree
import org.evoionosp.abstrak.data.diagnostics.DiagnosticsLog
import org.evoionosp.abstrak.data.diagnostics.LogSanitizer
import org.evoionosp.abstrak.data.download.repository.DownloadRepositoryImpl
import org.evoionosp.abstrak.data.network.ManagedOkHttpClients
import org.evoionosp.abstrak.diagnostics.AppStateLog
import org.evoionosp.abstrak.domain.audiobook.usecase.ResumeProgressDeliveryUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.SchedulePendingProgressSyncUseCase
import org.evoionosp.abstrak.domain.bookmark.usecase.SchedulePendingBookmarkSyncUseCase
import org.evoionosp.abstrak.domain.connectivity.usecase.FollowOfflineModeUseCase
import org.evoionosp.abstrak.domain.server.localnetwork.LocalNetworkAccess
import org.evoionosp.abstrak.domain.settings.AppSettingsStore
import org.evoionosp.abstrak.domain.stats.usecase.SchedulePendingListeningSyncUseCase
import org.evoionosp.abstrak.playback.Media3Logging
import org.evoionosp.abstrak.presentation.designsystem.theme.ColorPalette
import org.evoionosp.abstrak.presentation.designsystem.theme.ContrastLevel
import org.evoionosp.abstrak.presentation.designsystem.theme.ThemePreference
import org.evoionosp.abstrak.presentation.designsystem.theme.applyAppNightMode
import org.evoionosp.abstrak.presentation.ui.form.keepKeyboardBetweenTextFields
import org.evoionosp.abstrak.presentation.ui.image.CoverReloads
import org.evoionosp.abstrak.presentation.ui.image.coverImageLoader
import timber.log.Timber

@HiltAndroidApp
class AbstrakApplication :
    Application(),
    ImageLoaderFactory {
    @Inject
    lateinit var catalogSyncCoordinator: CatalogSyncCoordinator

    @Inject
    lateinit var httpClients: ManagedOkHttpClients

    @Inject
    lateinit var downloadRepository: DownloadRepositoryImpl

    @Inject
    lateinit var localNetworkAccess: LocalNetworkAccess

    @Inject
    lateinit var offlineModeState: OfflineModeState

    @Inject
    lateinit var schedulePendingProgressSync: SchedulePendingProgressSyncUseCase

    @Inject
    lateinit var schedulePendingBookmarkSync: SchedulePendingBookmarkSyncUseCase

    @Inject
    lateinit var schedulePendingListeningSync: SchedulePendingListeningSyncUseCase

    @Inject
    lateinit var resumeProgressDelivery: ResumeProgressDeliveryUseCase

    @Inject
    lateinit var appSettingsStore: AppSettingsStore

    @Inject
    lateinit var followOfflineMode: FollowOfflineModeUseCase

    @Inject
    lateinit var appIconCoordinator: AppIconCoordinator

    @Inject
    @Named("application_scope")
    lateinit var applicationScope: CoroutineScope

    @Inject
    lateinit var diagnosticsLog: DiagnosticsLog

    @Inject
    lateinit var appExitRecorder: AppExitRecorder

    @Inject
    lateinit var appStateLog: AppStateLog

    @Inject
    lateinit var coverReloads: CoverReloads

    @Inject
    lateinit var coverReloadCoordinator: CoverReloadCoordinator

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        // ahead of the content providers, which start before onCreate, so a crash in one is recorded too
        CrashRecorder.install(this)
    }

    override fun onCreate() {
        keepKeyboardBetweenTextFields()
        super.onCreate()
        val debuggable = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        logTrees(debuggable = debuggable, fileTree = DiagnosticsFileTree(diagnosticsLog)).forEach(Timber::plant)
        Media3Logging.install(debuggable)
        Timber.i("App started, cold start: %s (%d)", BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
        appStateLog.start()
        applicationScope.launch {
            appExitRecorder.recordNewExits()
        }
        followThemePreferenceWithNightMode()
        catalogSyncCoordinator.start()
        coverReloadCoordinator.start()
        appIconCoordinator.start()
        applicationScope.launch {
            prepareColorSchemes()
        }
        applicationScope.launch {
            downloadRepository.reconcileStorage()
            downloadRepository.followLocalNetworkDownloads(localNetworkAccess, offlineModeState.isEnabled)
        }
        applicationScope.launch {
            schedulePendingProgressSync()
            schedulePendingBookmarkSync()
            schedulePendingListeningSync()
        }
        applicationScope.launch { resumeProgressDelivery() }
        applicationScope.launch {
            followOfflineMode().collect()
        }
    }

    /** Keeps the system's per-app night mode in step with the theme, so the splash screen matches it. */
    private fun followThemePreferenceWithNightMode() {
        appSettingsStore.settings
            .map { ThemePreference.fromName(it.themePreference) }
            .distinctUntilChanged()
            .onEach { applyAppNightMode(this, it) }
            .catch { Timber.w(it, "Could not follow the theme preference with the night mode") }
            .launchIn(applicationScope)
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

    override fun newImageLoader(): ImageLoader = coverImageLoader(this, httpClients.coverCallFactory, coverReloads)
}

/** Every build keeps warnings and errors in the diagnostics file; only debug builds log to logcat too. */
internal fun logTrees(
    debuggable: Boolean,
    fileTree: Timber.Tree,
): List<Timber.Tree> = if (debuggable) listOf(SanitizingDebugTree(), fileTree) else listOf(fileTree)

internal class SanitizingDebugTree : Timber.DebugTree() {
    override fun log(
        priority: Int,
        tag: String?,
        message: String,
        t: Throwable?,
    ) {
        super.log(priority, tag?.let(LogSanitizer::sanitize), LogSanitizer.sanitizeTimberMessage(message, t), null)
    }
}
