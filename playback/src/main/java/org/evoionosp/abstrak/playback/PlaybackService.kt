package org.evoionosp.abstrak.playback
import android.os.Bundle
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.bookmark.usecase.AddBookmarkResult

@AndroidEntryPoint
class PlaybackService : MediaLibraryService() {
    @Inject
    lateinit var player: ExoPlayer

    @Inject
    lateinit var dataSourceFactory: DataSource.Factory

    @Inject
    lateinit var playbackBookmarks: PlaybackBookmarks

    // an error in one of its jobs is logged, not a crash that takes playback down with it
    private val serviceScope =
        CoroutineScope(
            SupervisorJob() + Dispatchers.Main.immediate +
                CoroutineExceptionHandler { _, error -> Log.w(TAG, "Playback service work failed", error) },
        )
    private var mediaLibrarySession: MediaLibrarySession? = null

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val bitmapLoader =
            CacheBitmapLoader(
                DataSourceBitmapLoader
                    .Builder(this)
                    .setDataSourceFactory(dataSourceFactory)
                    .build(),
            )
        mediaLibrarySession =
            MediaLibrarySession
                .Builder(this, player, LibrarySessionCallback())
                .setBitmapLoader(bitmapLoader)
                .setMediaButtonPreferences(listOf(addBookmarkButton()))
                .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = mediaLibrarySession

    /** "Add bookmark" on the media notification and lock screen, with Media3's own bookmark icon. */
    @OptIn(UnstableApi::class)
    private fun addBookmarkButton(): CommandButton =
        CommandButton
            .Builder(CommandButton.ICON_BOOKMARK_UNFILLED)
            .setDisplayName(getString(R.string.playback_add_bookmark))
            .setSessionCommand(PlaybackCommands.ADD_BOOKMARK)
            .build()

    override fun onDestroy() {
        serviceScope.cancel()
        mediaLibrarySession?.run {
            player.release()
            release()
            mediaLibrarySession = null
        }
        super.onDestroy()
    }

    private inner class LibrarySessionCallback : MediaLibrarySession.Callback {
        @OptIn(UnstableApi::class)
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
            // bookmarking is for the media notification and lock screen, car and watch apps and the
            // app itself, not for any app that connects
            if (session.isMediaNotificationController(controller) ||
                session.isAutoCompanionController(controller) ||
                session.isAutomotiveController(controller) ||
                controller.isTrusted
            ) {
                commands.add(PlaybackCommands.ADD_BOOKMARK)
            }
            return MediaSession.ConnectionResult
                .AcceptedResultBuilder(session)
                .setAvailableSessionCommands(commands.build())
                .build()
        }

        @OptIn(UnstableApi::class)
        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction != PlaybackCommands.ACTION_ADD_BOOKMARK) {
                return super.onCustomCommand(session, controller, customCommand, args)
            }
            // answers once the bookmark is in, not before it was tried
            val result = SettableFuture.create<SessionResult>()
            serviceScope.launch {
                try {
                    val added = playbackBookmarks.addAtPlaybackPosition()
                    val succeeded = added is AddBookmarkResult.Added || added is AddBookmarkResult.AlreadyBookmarked
                    result.set(
                        SessionResult(
                            if (succeeded) SessionResult.RESULT_SUCCESS else SessionError.ERROR_INVALID_STATE,
                        ),
                    )
                } finally {
                    result.set(SessionResult(SessionError.ERROR_UNKNOWN))
                }
            }
            return result
        }
    }

    private companion object {
        const val TAG = "PlaybackService"
    }
}
