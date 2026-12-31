package org.evoionosp.abstrak.playback
import android.content.Intent
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.FutureCallback
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.bookmark.usecase.AddBookmarkResult
import timber.log.Timber

/**
 * The playback session's answers to its controllers: the app, the media notification, headsets, cars. What fails
 * here is logged, naming the controller by its kind, never its package, which the log would take for a host name.
 */
@OptIn(UnstableApi::class)
internal class PlaybackSessionCallback(
    private val appPackage: String,
    private val scope: CoroutineScope,
    private val resumeLastBook: suspend (forPlayback: Boolean) -> MediaSession.MediaItemsWithStartPosition?,
    private val mediaButtonStart: MediaButtonStart? = null,
    private val addBookmark: suspend () -> AddBookmarkResult?,
) : MediaLibrarySession.Callback {
    @OptIn(UnstableApi::class)
    override fun onConnect(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
    ): MediaSession.ConnectionResult {
        val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
        // bookmarking is for the notification, car and watch apps and the app itself, not any app that connects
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
        scope.launch {
            try {
                val added = addBookmark()
                val succeeded = added is AddBookmarkResult.Added || added is AddBookmarkResult.AlreadyBookmarked
                result.set(
                    SessionResult(
                        if (succeeded) SessionResult.RESULT_SUCCESS else SessionError.ERROR_INVALID_STATE,
                    ),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Adding a bookmark from %s failed", session.describe(controller))
            } finally {
                result.set(SessionResult(SessionError.ERROR_UNKNOWN))
            }
        }
        return result
    }

    // Setting media items comes here too. The app doesn't resolve items without a URI, such as a book's id from a car
    // or a voice assistant, so Media3's default failure stands, and is logged.
    override fun onAddMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: MutableList<MediaItem>,
    ): ListenableFuture<MutableList<MediaItem>> =
        super.onAddMediaItems(mediaSession, controller, mediaItems).alsoOnFailure { error ->
            val from = mediaSession.describe(controller)
            if (error is UnsupportedOperationException) {
                Timber.i("%d media items from %s can't play: the app can't resolve them", mediaItems.size, from)
            } else {
                Timber.w(error, "Adding %d media items from %s failed", mediaItems.size, from)
            }
        }

    // A play with nothing loaded (a headset's or car's button, the system's media controls after the app closed), or
    // the system's resumption controls asking what the last book is (isForPlayback false): answered from the device.
    @OptIn(UnstableApi::class)
    override fun onPlaybackResumption(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        isForPlayback: Boolean,
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
        val from = mediaSession.describe(controller)
        if (isForPlayback) {
            Timber.i("Resuming playback, asked for by %s", from)
        } else {
            Timber.i("The last book, asked for by %s for its resumption controls", from)
        }
        val result = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
        val job =
            scope.launch(start = CoroutineStart.LAZY) {
                var resumed = false
                try {
                    val playlist = resumeLastBook(isForPlayback)
                    currentCoroutineContext().ensureActive()
                    if (playlist == null) Timber.i("No last book to resume for %s", from)
                    resumed = playlist?.mediaItems?.isNotEmpty() == true
                    result.set(playlist ?: NOTHING_TO_RESUME)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "Resuming playback for %s failed", from)
                } finally {
                    result.set(NOTHING_TO_RESUME)
                    if (isForPlayback) mediaButtonStart?.onResumptionFinished(coroutineContext.job, resumed)
                }
            }
        val deadline =
            scope.launch {
                delay(MediaButtonStart.RESUMPTION_BUDGET_MILLIS)
                job.cancel()
                result.set(NOTHING_TO_RESUME)
            }
        job.invokeOnCompletion {
            deadline.cancel()
            result.set(NOTHING_TO_RESUME)
        }
        if (isForPlayback) mediaButtonStart?.onResumptionStarted(job)
        job.start()
        return result
    }

    @OptIn(UnstableApi::class)
    private fun MediaSession.describe(controller: MediaSession.ControllerInfo): String =
        when {
            isMediaNotificationController(controller) -> "the media notification"
            isAutoCompanionController(controller) -> "Android Auto"
            isAutomotiveController(controller) -> "Android Automotive"
            controller.isMediaButton() -> "a media button"
            controller.packageName == appPackage -> "the app"
            controller.packageName == SYSTEM_UI_PACKAGE -> "the system's media controls"
            controller.isTrusted -> "a system controller"
            else -> "another app"
        }

    /** A headset's or car's button: what started the service, or a key the session passes on to itself. */
    @OptIn(UnstableApi::class)
    private fun MediaSession.ControllerInfo.isMediaButton(): Boolean {
        val type = connectionHints.getString(MediaSessionService.CONNECTION_HINT_KEY_CONTROLLER_INFO_TYPE)
        return type == Intent.ACTION_MEDIA_BUTTON ||
            (packageName == appPackage && controllerVersion == MediaSession.ControllerInfo.LEGACY_CONTROLLER_VERSION)
    }

    private companion object {
        const val SYSTEM_UI_PACKAGE = "com.android.systemui"

        /** Nothing to play: Media3 plays nothing and, unlike for a failure, logs nothing. */
        val NOTHING_TO_RESUME =
            MediaSession.MediaItemsWithStartPosition(ImmutableList.of(), C.INDEX_UNSET, C.TIME_UNSET)
    }
}

private fun <T> ListenableFuture<T>.alsoOnFailure(onFailure: (Throwable) -> Unit): ListenableFuture<T> =
    also {
        Futures.addCallback(
            it,
            object : FutureCallback<T> {
                override fun onSuccess(result: T) = Unit

                override fun onFailure(error: Throwable) = onFailure(error)
            },
            MoreExecutors.directExecutor(),
        )
    }
