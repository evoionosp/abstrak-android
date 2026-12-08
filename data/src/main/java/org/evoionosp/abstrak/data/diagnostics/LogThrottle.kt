package org.evoionosp.abstrak.data.diagnostics

/**
 * Lets one log line through per [windowMillis] and counts the ones it holds back, so something that keeps failing (a
 * player retrying a load, requests failing one after another) can't fill the log with the same line.
 */
class LogThrottle(
    private val windowMillis: Long,
    private val nowMillis: () -> Long = { System.nanoTime() / NANOS_PER_MILLI },
) {
    private var lastPassedAtMillis: Long? = null
    private var heldBack = 0

    /** Null when the line is held back; otherwise how many lines were held back since the last one through. */
    @Synchronized
    fun pass(): Int? {
        val now = nowMillis()
        val last = lastPassedAtMillis
        if (last != null && now - last < windowMillis) {
            heldBack++
            return null
        }
        lastPassedAtMillis = now
        return heldBack.also { heldBack = 0 }
    }

    private companion object {
        const val NANOS_PER_MILLI = 1_000_000L
    }
}

/** What a log line says after a [LogThrottle] held some back: nothing when it held none. */
fun heldBackNote(heldBack: Int): String = if (heldBack > 0) " ($heldBack more like it held back)" else ""

/** The classes of a throwable and its causes, outermost first, for a line that mustn't quote their messages. */
fun Throwable.causeClasses(): String =
    generateSequence(this) { it.cause }
        .take(MAX_CAUSES)
        .joinToString(" caused by ") { it.javaClass.simpleName.ifEmpty { it.javaClass.name } }

private const val MAX_CAUSES = 5
