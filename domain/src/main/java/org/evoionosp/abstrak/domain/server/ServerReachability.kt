package org.evoionosp.abstrak.domain.server
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * Whether the server is out of reach: a request to it timed out or couldn't connect, a moment ago. What the user
 * waits for skips its wait for the server meanwhile, and asks anyway in the background; background work keeps trying.
 * The next answer from the server, or the network coming back, ends it.
 */
fun interface ServerReachability {
    fun isUnreachable(): Boolean

    /** Each time the server is in reach again after it was out of reach: it answered, or the network came back. */
    val backInReach: Flow<Unit> get() = emptyFlow()

    /** Each answer from the server, whatever it says: it's in reach then. */
    val answers: Flow<Unit> get() = emptyFlow()

    /** Each time a minute out of reach runs out with no answer from the server: it may be in reach again. */
    val outOfReachLapsed: Flow<Unit> get() = emptyFlow()
}
