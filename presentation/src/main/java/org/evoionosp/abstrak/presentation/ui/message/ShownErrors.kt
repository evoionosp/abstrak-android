package org.evoionosp.abstrak.presentation.ui.message
import timber.log.Timber

/**
 * Leaves a breadcrumb in the log for each error or warning the user is shown, naming what it says and where, so a
 * report tells what they saw: `Showed error NETWORK on Library refresh`. The same one again within
 * [REPEAT_WINDOW_MILLIS] leaves no second line.
 */
object ShownErrors {
    private const val REPEAT_WINDOW_MILLIS = 10_000L
    private const val NANOS_PER_MILLI = 1_000_000L
    private val lastShownAt = HashMap<String, Long>()

    internal var nowMillis: () -> Long = { System.nanoTime() / NANOS_PER_MILLI }

    fun error(
        kind: String,
        where: String,
    ) = record("error $kind on $where")

    fun warning(
        kind: String,
        where: String,
    ) = record("warning $kind on $where")

    private fun record(shown: String) {
        val now = nowMillis()
        synchronized(lastShownAt) {
            val last = lastShownAt[shown]
            if (last != null && now - last < REPEAT_WINDOW_MILLIS) return
            lastShownAt[shown] = now
        }
        Timber.i("Showed %s", shown)
    }

    /** For tests, which share the process: what one showed mustn't hold back another's line. */
    internal fun forgetAll() = synchronized(lastShownAt) { lastShownAt.clear() }
}
