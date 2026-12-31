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

    /** Non-cover answers, and a completed cover response that ends an outage or confirms the end of one. */
    val answers: Flow<Unit> get() = emptyFlow()

    /** Each time the outage's cover retry deadline passes without a non-cover answer or a completed cover response. */
    val outOfReachLapsed: Flow<Unit> get() = emptyFlow()
}
