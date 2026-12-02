package org.evoionosp.abstrak.data.network
import org.evoionosp.abstrak.domain.server.AskedByUser
import org.evoionosp.abstrak.domain.server.ServerReachability
import org.evoionosp.abstrak.domain.server.SingleFlight

/**
 * Joins the request on its way for [key], unless the user waits on this one while the server is out of reach: then it
 * sends its own, one short try ([ServerCallLimits.askedWhileUnreachable]), rather than wait on background work's.
 */
internal suspend fun <K : Any, V> SingleFlight<K, V>.joinOrTry(
    reachability: ServerReachability,
    key: K,
    block: suspend () -> V,
): V = if (AskedByUser.isCurrent() && reachability.isUnreachable()) block() else run(key, block)
