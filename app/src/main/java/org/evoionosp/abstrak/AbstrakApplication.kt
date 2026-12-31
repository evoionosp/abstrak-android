package org.evoionosp.abstrak
import android.app.Application
import android.content.Context
import android.content.pm.ApplicationInfo
import coil.ImageLoader
import coil.ImageLoaderFactory
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import javax.inject.Named
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.appicon.AppIconCoordinator
import org.evoionosp.abstrak.catalog.CatalogSyncCoordinator
import org.evoionosp.abstrak.cover.CoverReloadCoordinator
import org.evoionosp.abstrak.data.diagnostics.AppExitRecorder
import org.evoionosp.abstrak.data.diagnostics.CrashRecorder
import org.evoionosp.abstrak.data.diagnostics.DiagnosticsFileTree
import org.evoionosp.abstrak.data.diagnostics.DiagnosticsLog
import org.evoionosp.abstrak.data.diagnostics.LogSanitizer
import org.evoionosp.abstrak.data.network.ManagedOkHttpClients
import org.evoionosp.abstrak.diagnostics.AppStateLog
import org.evoionosp.abstrak.download.DownloadsCoordinator
import org.evoionosp.abstrak.playback.Media3Logging
import org.evoionosp.abstrak.presentation.ui.form.keepKeyboardBetweenTextFields
import org.evoionosp.abstrak.presentation.ui.image.CoverReloads
import org.evoionosp.abstrak.presentation.ui.image.coverImageLoader
import org.evoionosp.abstrak.sync.PendingSyncCoordinator
import org.evoionosp.abstrak.theme.ThemeCoordinator
import timber.log.Timber

@HiltAndroidApp
class AbstrakApplication :
    Application(),
    ImageLoaderFactory {
    @Inject
    lateinit var diagnosticsLog: DiagnosticsLog

    @Inject
    lateinit var appExitRecorder: AppExitRecorder

    @Inject
    lateinit var appStateLog: AppStateLog

    @Inject
    lateinit var themeCoordinator: ThemeCoordinator

    @Inject
    lateinit var catalogSyncCoordinator: CatalogSyncCoordinator

    @Inject
    lateinit var coverReloadCoordinator: CoverReloadCoordinator

    @Inject
    lateinit var appIconCoordinator: AppIconCoordinator

    @Inject
    lateinit var downloadsCoordinator: DownloadsCoordinator

    @Inject
    lateinit var pendingSyncCoordinator: PendingSyncCoordinator

    @Inject
    lateinit var httpClients: ManagedOkHttpClients

    @Inject
    lateinit var coverReloads: CoverReloads

    @Inject
    @Named("application_scope")
    lateinit var applicationScope: CoroutineScope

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
        themeCoordinator.start()
        catalogSyncCoordinator.start()
        coverReloadCoordinator.start()
        appIconCoordinator.start()
        downloadsCoordinator.start()
        pendingSyncCoordinator.start()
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
