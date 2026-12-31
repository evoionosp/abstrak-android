package org.evoionosp.abstrak.data.diagnostics
import android.util.Log
import java.time.Clock
import java.time.ZonedDateTime
import timber.log.Timber

/**
 * Keeps app events (info), warnings and errors in the [DiagnosticsLog]: one entry each, with the local time and its
 * offset, the level and the class that logged it, then the message and stack trace, sanitized. It never throws.
 */
class DiagnosticsFileTree(
    private val log: DiagnosticsLog,
    private val clock: Clock = Clock.systemDefaultZone(),
) : Timber.Tree() {
    override fun isLoggable(
        tag: String?,
        priority: Int,
    ): Boolean = priority >= Log.INFO

    override fun log(
        priority: Int,
        tag: String?,
        message: String,
        t: Throwable?,
    ) {
        try {
            val time = DIAGNOSTICS_TIME.format(ZonedDateTime.now(clock))
            log.append(
                "$time ${level(
                    priority,
                )} ${LogSanitizer.sanitize(tag ?: callerTag())}: ${LogSanitizer.sanitizeTimberMessage(message, t)}",
            )
        } catch (_: Exception) {
            // logging never takes the app down
        }
    }

    /** The simple name of the class that called Timber, read off the stack as Timber's DebugTree does. */
    private fun callerTag(): String {
        val ownClass = javaClass.name
        val caller =
            Throwable().stackTrace.firstOrNull { frame ->
                !frame.className.startsWith(TIMBER_PACKAGE) && frame.className != ownClass
            }
        return caller
            ?.className
            ?.substringAfterLast('.')
            ?.substringBefore('$')
            ?.takeIf { it.isNotEmpty() } ?: UNKNOWN_TAG
    }

    private fun level(priority: Int): String =
        when (priority) {
            Log.INFO -> "I"
            Log.WARN -> "W"
            Log.ERROR -> "E"
            else -> "A"
        }

    private companion object {
        const val TIMBER_PACKAGE = "timber.log."
        const val UNKNOWN_TAG = "?"
    }
}
