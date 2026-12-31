package org.evoionosp.abstrak.playback
import android.content.Intent
import android.os.Build
import androidx.annotation.OptIn
import androidx.annotation.RequiresApi
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.settings.AppSettingsStore
import timber.log.Timber

@AndroidEntryPoint
class PlaybackService : MediaLibraryService() {
    @Inject
    lateinit var player: ExoPlayer

    @Inject
    lateinit var sessionArtwork: SessionArtwork

    @Inject
    lateinit var playbackBookmarks: PlaybackBookmarks

    @Inject
    lateinit var playbackConnection: PlaybackConnection

    @Inject
    lateinit var appSettingsStore: AppSettingsStore

    @Inject
    lateinit var chapterNavigator: ChapterNavigator

    @Inject
    lateinit var streamHealth: StreamHealth

    private val serviceScope =
        CoroutineScope(
            SupervisorJob() + Dispatchers.Main.immediate +
                CoroutineExceptionHandler { _, error -> Timber.w(error, "Playback service work failed") },
        )
    private var mediaLibrarySession: MediaLibrarySession? = null
    private lateinit var mediaButtonStart: MediaButtonStart

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        // the one place player errors are logged: they happen whoever drives the player, the app or not
        player.addAnalyticsListener(PlaybackEventLog())
        player.addAnalyticsListener(StreamWatch(streamHealth))
        setListener(ForegroundStartLog)
        val bitmapLoader = sessionArtwork.bitmapLoader(this, serviceScope)
        mediaButtonStart =
            MediaButtonStart(serviceScope, hasMedia = { player.mediaItemCount > 0 }) {
                Timber.i("A media button started the playback service with nothing to play: it stops")
                stopWithoutPlaying()
            }
        val sessionPlayer = SessionPlayer(player, chapterNavigator, playbackConnection::cancelResumption)
        val session =
            MediaLibrarySession
                .Builder(
                    this,
                    sessionPlayer,
                    PlaybackSessionCallback(
                        packageName,
                        serviceScope,
                        playbackConnection::resumeLastBook,
                        mediaButtonStart,
                    ) { playbackBookmarks.addAtPlaybackPosition() },
                ).setBitmapLoader(bitmapLoader)
                .setMediaButtonPreferences(sessionButtons(this, sessionPlayer.skip))
                .build()
        mediaLibrarySession = session
        followSkipSettings(sessionPlayer, session)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = mediaLibrarySession

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        if (intent?.action == Intent.ACTION_MEDIA_BUTTON) mediaButtonStart.onMediaButton()
        return super.onStartCommand(intent, flags, startId)
    }

    /** The session's skip buttons change as soon as the skip settings do, and go by chapters only in a book with some. */
    @OptIn(UnstableApi::class)
    private fun followSkipSettings(
        sessionPlayer: SessionPlayer,
        session: MediaSession,
    ) {
        serviceScope.launch {
            combine(appSettingsStore.settings, chapterNavigator.hasChapters) { settings, hasChapters ->
                SessionSkip(
                    settings.skipBackwardSeconds,
                    settings.skipForwardSeconds,
                    skipsChapters = settings.mediaButtonsSkipChapters && hasChapters,
                )
            }.distinctUntilChanged()
                .collect { skip ->
                    sessionPlayer.skip = skip
                    session.setMediaButtonPreferences(sessionButtons(this@PlaybackService, skip))
                }
        }
    }

    @OptIn(UnstableApi::class)
    override fun onDestroy() {
        clearListener()
        serviceScope.cancel()
        mediaLibrarySession?.run {
            player.release()
            release()
            mediaLibrarySession = null
        }
        super.onDestroy()
    }
}

/** Android 12 and later refuse to start a foreground service from the background in most cases. */
@OptIn(UnstableApi::class)
internal object ForegroundStartLog : MediaSessionService.Listener {
    @RequiresApi(Build.VERSION_CODES.S)
    override fun onForegroundServiceStartNotAllowedException() {
        Timber.w(
            "The playback notification couldn't start in the foreground: Android didn't allow it from the background",
        )
    }
}
