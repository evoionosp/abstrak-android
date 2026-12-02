package org.evoionosp.abstrak.domain.audiobook.sync
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.withContext
import org.evoionosp.abstrak.domain.server.ServerReachability

/**
 * Whether progress goes to the server now, from a fresh save or the queue. While the server is out of reach
 * ([ServerReachability]), saves wait in the queue, but for one try a minute, which can be what ends it: the try whose
 * failure put the server out of reach counts as one. The sign-out's flush always tries ([SignOutFlush]).
 */
@Singleton
class ProgressSendGate internal constructor(
    private val serverReachability: ServerReachability,
    private val nowMillis: () -> Long,
) {
    @Inject
    constructor(
        serverReachability: ServerReachability,
    ) : this(serverReachability, { System.nanoTime() / NANOS_PER_MILLI })

    /** When the last progress try went out, on [nowMillis]'s clock; null before the first. */
    private var lastTryAtMillis: Long? = null

    @Synchronized
    fun mayTry(): Boolean {
        val now = nowMillis()
        val last = lastTryAtMillis
        val tooSoon = last != null && now - last < TRY_SPACING_MILLIS
        if (tooSoon && serverReachability.isUnreachable() && !SignOutFlush.isCurrent()) return false
        lastTryAtMillis = now
        return true
    }

    private companion object {
        /** While the server is out of reach, at most one progress try in this long. */
        const val TRY_SPACING_MILLIS = 60_000L
        const val NANOS_PER_MILLI = 1_000_000L
    }
}

/**
 * The progress a sign-out saves on its way out: it tries the server once, with its normal limit, even while the server
 * is out of reach, as this sign-in has no later for it.
 */
object SignOutFlush {
    private val flushing = ThreadLocal<Boolean>()

    /** Runs [block] as the sign-out's flush, the coroutines it starts included. */
    suspend fun <T> run(block: suspend () -> T): T = withContext(flushing.asContextElement(true)) { block() }

    fun isCurrent(): Boolean = flushing.get() == true
}
