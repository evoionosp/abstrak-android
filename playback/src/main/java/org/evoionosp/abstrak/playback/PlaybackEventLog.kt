package org.evoionosp.abstrak.playback
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import java.io.IOException
import org.evoionosp.abstrak.data.diagnostics.LogSanitizer
import org.evoionosp.abstrak.data.diagnostics.LogThrottle
import org.evoionosp.abstrak.data.diagnostics.causeClasses
import org.evoionosp.abstrak.data.diagnostics.heldBackNote
import timber.log.Timber

/**
 * Logs what the service's player does, whoever drives it (the app, the notification, a headset, a car): each player
 * error with its code and cause, the load and audio errors it recovers from, and breadcrumbs of play and pause,
 * seeks, track changes, speed and the end of a book. The errors it recovers from are held back to one line a minute
 * of each kind, so a retry loop can't fill the log. Tracks go by their index; never a URL or a title.
 */
@OptIn(UnstableApi::class)
internal class PlaybackEventLog(
    nowMillis: () -> Long = SystemClock::elapsedRealtime,
) : AnalyticsListener {
    private val loadErrors = LogThrottle(THROTTLE_WINDOW_MILLIS, nowMillis)
    private val audioErrors = LogThrottle(THROTTLE_WINDOW_MILLIS, nowMillis)

    override fun onPlayerError(
        eventTime: EventTime,
        error: PlaybackException,
    ) {
        Timber.e(
            "%s",
            LogSanitizer.sanitize(
                "Playback failed: ${error.errorCodeName} at ${placeOf(eventTime)}${error.httpStatusNote()}",
                error,
            ),
        )
    }

    override fun onLoadError(
        eventTime: EventTime,
        loadEventInfo: LoadEventInfo,
        mediaLoadData: MediaLoadData,
        error: IOException,
        wasCanceled: Boolean,
    ) {
        if (wasCanceled) return
        val heldBack = loadErrors.pass() ?: return
        // the classes only: a message can quote the address
        Timber.w(
            "Loading %s failed: %s%s; the player tries again%s",
            placeOf(eventTime),
            error.causeClasses(),
            error.httpStatusNote(),
            heldBackNote(heldBack),
        )
    }

    override fun onAudioSinkError(
        eventTime: EventTime,
        audioSinkError: Exception,
    ) {
        val heldBack = audioErrors.pass() ?: return
        Timber.w(
            audioSinkError,
            "The audio output failed at %s; the player carries on%s",
            placeOf(eventTime),
            heldBackNote(heldBack),
        )
    }

    override fun onAudioCodecError(
        eventTime: EventTime,
        audioCodecError: Exception,
    ) {
        val heldBack = audioErrors.pass() ?: return
        Timber.w(
            audioCodecError,
            "The audio decoder failed at %s; the player carries on%s",
            placeOf(eventTime),
            heldBackNote(heldBack),
        )
    }

    override fun onPlayWhenReadyChanged(
        eventTime: EventTime,
        playWhenReady: Boolean,
        reason: Int,
    ) {
        Timber.i(
            "%s at %s (%s)",
            if (playWhenReady) "Play" else "Pause",
            placeOf(eventTime),
            playWhenReadyReason(reason),
        )
    }

    override fun onPlaybackSuppressionReasonChanged(
        eventTime: EventTime,
        playbackSuppressionReason: Int,
    ) {
        if (playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE) {
            Timber.i("Playback no longer held back, at %s", placeOf(eventTime))
        } else {
            Timber.i("Playback held back at %s (%s)", placeOf(eventTime), suppressionReason(playbackSuppressionReason))
        }
    }

    override fun onPositionDiscontinuity(
        eventTime: EventTime,
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int,
    ) {
        if (reason != Player.DISCONTINUITY_REASON_SEEK) return
        Timber.i("Seek from %s to %s", placeOf(oldPosition), placeOf(newPosition))
    }

    override fun onMediaItemTransition(
        eventTime: EventTime,
        mediaItem: MediaItem?,
        reason: Int,
    ) {
        when (reason) {
            Player.MEDIA_ITEM_TRANSITION_REASON_AUTO -> {
                Timber.i("Track %s started", trackOf(mediaItem, eventTime.currentWindowIndex))
            }

            Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED -> {
                Timber.i(
                    "Tracks set: %d, playing from %s",
                    eventTime.currentTimeline.windowCount,
                    placeOf(eventTime),
                )
            }

            else -> {
                Unit
            }
        }
    }

    override fun onPlaybackParametersChanged(
        eventTime: EventTime,
        playbackParameters: PlaybackParameters,
    ) {
        Timber.i("Speed %sx", playbackParameters.speed)
    }

    override fun onPlaybackStateChanged(
        eventTime: EventTime,
        state: Int,
    ) {
        if (state == Player.STATE_ENDED) Timber.i("Playback ended at %s", placeOf(eventTime))
    }

    private companion object {
        const val THROTTLE_WINDOW_MILLIS = 60_000L
        const val MILLIS_PER_SECOND = 1_000L

        fun placeOf(eventTime: EventTime): String {
            val timeline = eventTime.currentTimeline
            val index = eventTime.currentWindowIndex
            if (timeline.isEmpty || index !in 0 until timeline.windowCount) return "no track"
            val mediaItem = timeline.getWindow(index, Timeline.Window()).mediaItem
            return "track ${trackOf(mediaItem, index)} at ${eventTime.currentPlaybackPositionMs / MILLIS_PER_SECOND} s"
        }

        fun placeOf(position: Player.PositionInfo): String =
            "track ${trackOf(
                position.mediaItem,
                position.mediaItemIndex,
            )} at ${position.positionMs / MILLIS_PER_SECOND} s"

        /** The book's track index, which the app sets as the media id; where it's missing, the playlist position. */
        fun trackOf(
            mediaItem: MediaItem?,
            index: Int,
        ): String = mediaItem?.mediaId?.takeIf { it.isNotEmpty() } ?: index.toString()

        fun Throwable.httpStatusNote(): String =
            generateSequence(this) { it.cause }
                .take(MAX_CAUSES)
                .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
                .firstOrNull()
                ?.let { ", HTTP ${it.responseCode}" }
                .orEmpty()

        fun playWhenReadyReason(reason: Int): String =
            when (reason) {
                Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST -> "USER_REQUEST"
                Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS -> "AUDIO_FOCUS_LOSS"
                Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY -> "AUDIO_BECOMING_NOISY"
                Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE -> "REMOTE"
                Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM -> "END_OF_MEDIA_ITEM"
                Player.PLAY_WHEN_READY_CHANGE_REASON_SUPPRESSED_TOO_LONG -> "SUPPRESSED_TOO_LONG"
                else -> "reason $reason"
            }

        fun suppressionReason(reason: Int): String =
            when (reason) {
                Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS -> "TRANSIENT_AUDIO_FOCUS_LOSS"
                Player.PLAYBACK_SUPPRESSION_REASON_UNSUITABLE_AUDIO_OUTPUT -> "UNSUITABLE_AUDIO_OUTPUT"
                Player.PLAYBACK_SUPPRESSION_REASON_SCRUBBING -> "SCRUBBING"
                else -> "reason $reason"
            }

        const val MAX_CAUSES = 5
    }
}
