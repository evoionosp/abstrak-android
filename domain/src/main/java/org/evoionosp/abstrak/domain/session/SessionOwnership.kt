package org.evoionosp.abstrak.domain.session

/**
 * Whether a request's access token still speaks for the signed-in account. Server data is written only
 * while it does, so a slow response after a sign-out or another sign-in is dropped.
 */
fun interface SessionOwnership {
    suspend fun isCurrent(accessToken: String): Boolean
}
