package org.evoionosp.abstrak.playback
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

/**
 * How the book in the player streams, between the app's side of the player and the service's: whether it has played
 * since it was loaded ([hasPlayed]), and loads that keep failing while it plays on from what it has ([troubled]). Its
 * calls come on the main thread.
 */
@Singleton
class StreamHealth internal constructor(
    private val scope: CoroutineScope,
    private val elapsedMillis: () -> Long,
) {
    @Inject
    constructor(scope: CoroutineScope) : this(scope, SystemClock::elapsedRealtime)

    /** Whether the book in the player has played since it was loaded: until then, a failed stream isn't tried again. */
    @Volatile
    var hasPlayed: Boolean = false
        private set

    private val _troubled = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Once for each stretch of failed loads that lasts [TROUBLE_AFTER_MILLIS], once the book has played. */
    val troubled: Flow<Unit> = _troubled.asSharedFlow()

    /** When the failing stretch started, its loads' own start included; null while loads go well. */
    private var failingSince: Long? = null
    private var lastFailureAt: Long = 0L
    private var told = false
    private var telling: Job? = null

    /** A book is loaded: nothing of it has played yet. */
    fun onBookLoaded() {
        hasPlayed = false
        endStretch()
    }

    fun onPlaying() {
        hasPlayed = true
    }

    /** A load of the stream failed; it began at [loadStartedAtMillis], on [SystemClock.elapsedRealtime]'s clock. */
    fun onLoadFailed(loadStartedAtMillis: Long) {
        if (!hasPlayed) return
        val now = elapsedMillis()
        // a failure long after the last one starts a stretch of its own: the stream ran in between
        if (failingSince == null || now - lastFailureAt > STRETCH_GAP_MILLIS) {
            endStretch()
            failingSince = loadStartedAtMillis
        }
        lastFailureAt = now
        if (told || telling?.isActive == true) return
        val since = failingSince ?: return
        val stretch = since
        telling =
            scope.launch {
                delay(since + TROUBLE_AFTER_MILLIS - elapsedMillis())
                if (failingSince == stretch && !told) {
                    told = true
                    _troubled.tryEmit(Unit)
                }
            }
    }

    /** The stream gave what was asked, or the player stopped on an error: the failing stretch is over. */
    fun endStretch() {
        telling?.cancel()
        telling = null
        failingSince = null
        told = false
    }

    companion object {
        /** How long loads may fail while the book plays on from what it has, before the listener is told. */
        const val TROUBLE_AFTER_MILLIS = 10_000L

        /** Longer than Media3 waits between two tries of a load, 5 s at most, and a try that times out, 10 s. */
        private const val STRETCH_GAP_MILLIS = 20_000L
    }
}

/**
 * Media3's own retries, but for a book that hasn't played since it was loaded: its stream is tried once, so a server
 * that can't be reached says so at once instead of the player trying again for minutes.
 */
@OptIn(UnstableApi::class)
internal class StreamLoadPolicy(
    private val health: StreamHealth,
) : DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorInfo): Long =
        if (!health.hasPlayed && loadErrorInfo.exception is HttpDataSource.HttpDataSourceException) {
            C.TIME_UNSET
        } else {
            super.getRetryDelayMsFor(loadErrorInfo)
        }
}

/** Tells [StreamHealth] how the service's player streams. */
@OptIn(UnstableApi::class)
internal class StreamWatch(
    private val health: StreamHealth,
) : AnalyticsListener {
    override fun onIsPlayingChanged(
        eventTime: EventTime,
        isPlaying: Boolean,
    ) {
        if (isPlaying) health.onPlaying()
    }

    override fun onLoadError(
        eventTime: EventTime,
        loadEventInfo: LoadEventInfo,
        mediaLoadData: MediaLoadData,
        error: IOException,
        wasCanceled: Boolean,
    ) {
        if (loadEventInfo.uri.scheme !in STREAMED) return
        health.onLoadFailed(loadStartedAtMillis = loadEventInfo.elapsedRealtimeMs - loadEventInfo.loadDurationMs)
    }

    override fun onLoadCompleted(
        eventTime: EventTime,
        loadEventInfo: LoadEventInfo,
        mediaLoadData: MediaLoadData,
    ) = health.endStretch()

    // the buffer filled, or data came to play on: the stream gave what was asked
    override fun onIsLoadingChanged(
        eventTime: EventTime,
        isLoading: Boolean,
    ) {
        if (!isLoading) health.endStretch()
    }

    override fun onPlaybackStateChanged(
        eventTime: EventTime,
        state: Int,
    ) {
        if (state == Player.STATE_READY) health.endStretch()
    }

    override fun onPlayerError(
        eventTime: EventTime,
        error: PlaybackException,
    ) = health.endStretch()

    private companion object {
        val STREAMED = setOf("http", "https")
    }
}
