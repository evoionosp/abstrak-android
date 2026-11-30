package org.evoionosp.abstrak.domain.server

/**
 * Whether a typed address can be a server's base URL: an http(s) URL, or a bare host for the selected protocol.
 * Implementations use the HTTP clients' own URL parser; the check is syntactic only.
 */
fun interface ServerUrlValidator {
    fun isValidServerUrl(rawUrl: String): Boolean
}
