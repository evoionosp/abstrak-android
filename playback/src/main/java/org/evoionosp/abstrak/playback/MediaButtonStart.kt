package org.evoionosp.abstrak.playback
import android.app.Service
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.annotation.OptIn
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * Keeps a media button from getting the app stopped. A headset's or car's key that reaches the playback service while
 * the app isn't running starts it in the foreground, and Android stops the app unless the service then shows a
 * notification within seconds. Media3 shows one once something plays. A key that leaves nothing to play (no last book
 * to resume, or a key that needs a book loaded) has [stop] show one for a moment and stop the service instead.
 */
internal class MediaButtonStart(
    private val scope: CoroutineScope,
    private val hasMedia: () -> Boolean,
    private val stop: () -> Unit,
) {
    /** A media button started the service with nothing loaded, and nothing has come to play yet. */
    private var waiting = false
    private val resumptions = mutableSetOf<Job>()
    private var settling: Job? = null

    /** The service was started for a media button: unless a book is loaded, something must come to play. */
    fun onMediaButton() {
        if (hasMedia() || waiting) return
        waiting = true
        settling =
            scope.launch {
                // longer than Media3 holds a play key to tell a double press, which plays nothing
                delay(SETTLE_MILLIS)
                if (resumptions.isNotEmpty()) delay(RESUMPTION_BUDGET_MILLIS - SETTLE_MILLIS)
                stopUnlessPlaying(waitForResumption = false)
            }
    }

    fun onResumptionStarted(job: Job) {
        resumptions += job
    }

    /** A resumption has its answer: with a book, Media3 plays it and shows the notification itself. */
    fun onResumptionFinished(
        job: Job,
        resumed: Boolean,
    ) {
        if (!resumptions.remove(job)) return
        if (resumed) {
            waiting = false
            settling?.cancel()
        } else {
            stopUnlessPlaying()
        }
    }

    private fun stopUnlessPlaying(waitForResumption: Boolean = true) {
        if (!waiting || (waitForResumption && resumptions.isNotEmpty())) return
        waiting = false
        if (hasMedia()) return
        val pending = resumptions.toList()
        resumptions.clear()
        pending.forEach { it.cancel() }
        stop()
    }

    companion object {
        const val SETTLE_MILLIS = 1_000L
        const val RESUMPTION_BUDGET_MILLIS = 3_000L
    }
}

/**
 * Shows a notification for a moment and stops the service, as Media3 does for a start it can't serve: a service
 * started in the foreground with nothing to play would otherwise get the app stopped for never showing one.
 */
@OptIn(UnstableApi::class)
internal fun Service.stopWithoutPlaying() {
    val channelId = DefaultMediaNotificationProvider.DEFAULT_CHANNEL_ID
    NotificationManagerCompat.from(this).createNotificationChannel(
        NotificationChannelCompat
            .Builder(channelId, NotificationManagerCompat.IMPORTANCE_LOW)
            .setName(getString(DefaultMediaNotificationProvider.DEFAULT_CHANNEL_NAME_RESOURCE_ID))
            .build(),
    )
    val notification =
        NotificationCompat
            .Builder(this, channelId)
            .setSmallIcon(androidx.media3.session.R.drawable.media3_notification_small_icon)
            .setSilent(true)
            .build()
    val type =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
    try {
        ServiceCompat.startForeground(this, NOTHING_TO_PLAY_NOTIFICATION_ID, notification, type)
    } catch (e: IllegalStateException) {
        // Android 12 and later can refuse it; there's nothing to keep in the foreground then
        Timber.w(e, "The playback service couldn't show its notification before stopping")
    }
    ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    stopSelf()
}

/** Apart from the media notification's, which Media3 keeps. */
private const val NOTHING_TO_PLAY_NOTIFICATION_ID = 1002
