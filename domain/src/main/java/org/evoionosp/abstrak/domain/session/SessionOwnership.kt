package org.evoionosp.abstrak.domain.session

/**
 * Whether a request made with an access token still speaks for the signed-in account. Server data
 * a request brings back is written only while it does: once the user signs out or someone else
 * signs in, a slow response is dropped instead of filling the emptied database with the previous
 * account's data.
 */
fun interface SessionOwnership {
    suspend fun isCurrent(accessToken: String): Boolean
}
