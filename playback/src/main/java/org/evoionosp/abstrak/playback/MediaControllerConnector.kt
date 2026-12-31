package org.evoionosp.abstrak.playback

import android.content.ComponentName
import android.content.Context
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.MoreExecutors
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.suspendCancellableCoroutine

interface MediaControllerConnector {
    /** Throws when it can't connect; after [onDisconnected] runs, a new connection is needed. */
    suspend fun connect(onDisconnected: () -> Unit = {}): Player?
}

class SessionMediaControllerConnector
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : MediaControllerConnector {
        override suspend fun connect(onDisconnected: () -> Unit): Player? =
            suspendCancellableCoroutine { continuation ->
                val sessionToken =
                    SessionToken(context, ComponentName(context, PlaybackService::class.java))
                val controllerFuture =
                    MediaController
                        .Builder(context, sessionToken)
                        .setListener(
                            object : MediaController.Listener {
                                override fun onDisconnected(controller: MediaController) = onDisconnected()
                            },
                        ).buildAsync()
                controllerFuture.addListener({
                    // a failed connection fails the call instead of leaving it waiting forever
                    continuation.resumeWith(runCatching { controllerFuture.get() })
                }, MoreExecutors.directExecutor())
                continuation.invokeOnCancellation { controllerFuture.cancel(true) }
            }
    }
