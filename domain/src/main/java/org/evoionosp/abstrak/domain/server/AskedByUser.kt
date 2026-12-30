package org.evoionosp.abstrak.domain.server
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.withContext

/**
 * What the user asked for and waits on: a pull to refresh, Play of a book whose details aren't on the device, a retry.
 * While the server is out of reach ([ServerReachability]), each request it makes tries once with a short limit, and
 * doesn't wait for the same request on its way from background work, which keeps the usual limits.
 */
object AskedByUser {
    const val SHORT_TRY_MILLIS = 5_000L
    private val asked = ThreadLocal<Boolean>()

    /** Runs [block] as what the user asked for, the coroutines it starts included. */
    suspend fun <T> run(block: suspend () -> T): T = run(shortTry = false, block)

    /** Keep a refresh's short try even if one of its requests puts the server back in reach. */
    suspend fun <T> run(
        shortTry: Boolean,
        block: suspend () -> T,
    ): T = withContext(asked.asContextElement(shortTry || asked.get() == true)) { block() }

    /** Whether the work running on this thread is what the user asked for. */
    fun isCurrent(): Boolean = asked.get() != null

    fun needsShortTry(reachability: ServerReachability): Boolean =
        asked.get()?.let { it || reachability.isUnreachable() } == true
}
