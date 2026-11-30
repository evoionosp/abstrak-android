package org.evoionosp.abstrak.data.network
import javax.inject.Inject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.evoionosp.abstrak.domain.server.ServerUrlValidator

/**
 * Parses as the HTTP clients will, and refuses user info (never sent, but stored and logged), a query or
 * fragment (Retrofit drops them) and a "//" path (a mistyped scheme once https:// is put in front).
 */
class HttpServerUrlValidator
    @Inject
    constructor() : ServerUrlValidator {
        override fun isValidServerUrl(rawUrl: String): Boolean {
            if (rawUrl.isBlank()) return false
            val url = UrlUtils.normalizeBaseUrl(rawUrl).toHttpUrlOrNull() ?: return false
            return url.username.isEmpty() &&
                url.password.isEmpty() &&
                url.query == null &&
                url.fragment == null &&
                !url.encodedPath.startsWith("//") &&
                // Retrofit's own rule: a base URL's path ends in '/'.
                url.pathSegments.last().isEmpty()
        }
    }
