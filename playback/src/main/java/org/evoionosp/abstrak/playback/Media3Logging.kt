package org.evoionosp.abstrak.playback
import androidx.annotation.OptIn
import androidx.media3.common.util.Log
import androidx.media3.common.util.UnstableApi
import java.util.concurrent.ConcurrentHashMap
import org.evoionosp.abstrak.data.diagnostics.LogSanitizer
import org.evoionosp.abstrak.data.diagnostics.LogThrottle
import org.evoionosp.abstrak.data.diagnostics.heldBackNote
import timber.log.Timber

/**
 * Routes Media3's own log through Timber, tagged [TAG], so its warnings and errors reach the diagnostics file and are
 * sanitized like every other line. Its debug and info lines stay debug lines, for logcat in debug builds; release
 * builds don't make them at all.
 */
@OptIn(UnstableApi::class)
object Media3Logging {
    const val TAG = "Media3"

    fun install(debuggable: Boolean) {
        Log.setLogger(TimberMedia3Logger())
        Log.setLogLevel(if (debuggable) Log.LOG_LEVEL_ALL else Log.LOG_LEVEL_WARNING)
    }
}

/** Media3's warnings are held back to one a minute of each kind: it repeats some for as long as their cause lasts. */
@OptIn(UnstableApi::class)
internal class TimberMedia3Logger(
    private val nowMillis: () -> Long = { System.nanoTime() / NANOS_PER_MILLI },
) : Log.Logger {
    private val throttles = ConcurrentHashMap<String, LogThrottle>()

    override fun d(
        tag: String,
        message: String,
        throwable: Throwable?,
    ) = debug(tag, message, throwable)

    override fun i(
        tag: String,
        message: String,
        throwable: Throwable?,
    ) = debug(tag, message, throwable)

    override fun w(
        tag: String,
        message: String,
        throwable: Throwable?,
    ) {
        val heldBack = throttleOf(tag, message).pass() ?: return
        Timber
            .tag(
                Media3Logging.TAG,
            ).w("%s", LogSanitizer.sanitize("$tag: $message${heldBackNote(heldBack)}", throwable))
    }

    /** A warning's kind is its tag and what it says before its details ("Failed to load bitmap: …"). */
    private fun throttleOf(
        tag: String,
        message: String,
    ): LogThrottle {
        if (throttles.size >= MAX_KINDS) throttles.clear()
        return throttles.getOrPut("$tag: ${message.substringBefore(':')}") { LogThrottle(WINDOW_MILLIS, nowMillis) }
    }

    override fun e(
        tag: String,
        message: String,
        throwable: Throwable?,
    ) {
        if (tag == PLAYER_TAG && message == PLAYER_ERROR) {
            debug(tag, message, throwable)
        } else {
            Timber.tag(Media3Logging.TAG).e("%s", LogSanitizer.sanitize("$tag: $message", throwable))
        }
    }

    private fun debug(
        tag: String,
        message: String,
        throwable: Throwable?,
    ) {
        Timber.tag(Media3Logging.TAG).d("%s", LogSanitizer.sanitize("$tag: $message", throwable))
    }

    private companion object {
        /** Media3 logs every player error here, which the service's player listener logs with its code and cause. */
        const val PLAYER_TAG = "ExoPlayerImplInternal"
        const val PLAYER_ERROR = "Playback error"
        const val WINDOW_MILLIS = 60_000L
        const val MAX_KINDS = 64
        const val NANOS_PER_MILLI = 1_000_000L
    }
}
