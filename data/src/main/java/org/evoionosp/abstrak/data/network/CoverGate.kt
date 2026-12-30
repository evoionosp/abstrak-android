package org.evoionosp.abstrak.data.network
import java.io.IOException
import okhttp3.Interceptor
import okhttp3.Response

/** What a cover asked of the server while it's out of reach fails with, before it leaves the device. */
class ServerOutOfReachException : IOException("The server is out of reach")

/**
 * Keeps covers to the device while the server is out of reach ([isUnreachable]): one the device keeps shows from there
 * without a request, and one it doesn't fails at once, to load once the server is in reach again.
 */
internal class CoverGate(
    private val isUnreachable: () -> Boolean,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        if (isUnreachable()) throw ServerOutOfReachException()
        return chain.proceed(chain.request())
    }
}
