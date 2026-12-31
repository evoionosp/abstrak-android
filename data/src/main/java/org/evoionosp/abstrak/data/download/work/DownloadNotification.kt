package org.evoionosp.abstrak.data.download.work

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.ForegroundInfo
import java.util.concurrent.atomic.AtomicInteger
import org.evoionosp.abstrak.data.R

/** What a download shows while it runs: how far it is, and Cancel. Each has its own, so two chains show both. */
internal class DownloadNotification(
    private val context: Context,
) {
    private val id = nextId.getAndIncrement()

    fun foregroundInfo(
        audiobookId: String,
        doneCount: Int,
        totalCount: Int,
    ): ForegroundInfo {
        ensureChannel()
        val notification =
            NotificationCompat
                .Builder(context, CHANNEL_ID)
                .setContentTitle(context.getString(R.string.download_notification_title))
                .setContentText(
                    context.getString(R.string.download_notification_progress, doneCount, totalCount),
                ).setSmallIcon(android.R.drawable.stat_sys_download)
                .setOngoing(true)
                .setProgress(totalCount, doneCount, false)
                .setContentIntent(openApp(audiobookId))
                .addAction(
                    android.R.drawable.ic_menu_close_clear_cancel,
                    context.getString(R.string.download_notification_cancel),
                    cancel(audiobookId),
                ).build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(id, notification)
        }
    }

    private fun openApp(audiobookId: String): PendingIntent? =
        appLaunchIntent()?.let { launch ->
            PendingIntent.getActivity(
                context,
                audiobookId.hashCode(),
                launch,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }

    private fun cancel(audiobookId: String): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            CANCEL_REQUEST_CODE_BASE + audiobookId.hashCode(),
            Intent(context, DownloadCancelReceiver::class.java).apply {
                action = DownloadCancelReceiver.ACTION_CANCEL_DOWNLOAD
                putExtra(DownloadCancelReceiver.EXTRA_BOOK, audiobookId)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun ensureChannel() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.download_notification_channel),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
    }

    /** Targets the activity, not its launcher entry: entries change with the app icon and may be switched off. */
    private fun appLaunchIntent(): Intent? {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
        val activity =
            context.packageManager
                .resolveActivity(launch, 0)
                ?.activityInfo
                ?.targetActivity ?: return launch
        return launch.setClassName(context, activity)
    }

    private companion object {
        const val CHANNEL_ID = "abstrak-downloads"
        const val CANCEL_REQUEST_CODE_BASE = 43_000
        val nextId = AtomicInteger(41_000)
    }
}
