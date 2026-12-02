package org.evoionosp.abstrak.data.network
import java.io.IOException
import okhttp3.Interceptor
import okhttp3.Response
import org.evoionosp.abstrak.domain.library.model.CatalogError

/**
 * What a request turned away for the want of local network access fails with: an [IOException], so it's handled as a
 * request that failed, but no sign that the server is out of reach.
 */
class LocalNetworkAccessException : IOException("Local network access isn't granted")

/** The error a request to the catalog that failed with this exception reports: no connection, or no local network access. */
internal fun IOException.toCatalogError(): CatalogError =
    if (this is LocalNetworkAccessException) CatalogError.LOCAL_NETWORK_ACCESS else CatalogError.NETWORK

/**
 * Turns away, before it connects, a request that Android 17 would drop after the connect limit for the want of local
 * network access ([refuses], the clients' `LocalNetworkGate`).
 */
class LocalNetworkAccessInterceptor(
    private val refuses: (host: String) -> Boolean,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        if (refuses(chain.request().url.host)) throw LocalNetworkAccessException()
        return chain.proceed(chain.request())
    }
}
