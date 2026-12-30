package org.evoionosp.abstrak.data.network
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.Response
import org.evoionosp.abstrak.data.diagnostics.LogThrottle
import org.evoionosp.abstrak.data.diagnostics.heldBackNote
import org.evoionosp.abstrak.domain.connection.ConnectionSettingsStore
import org.evoionosp.abstrak.domain.connection.model.isValidHeaderValue
import timber.log.Timber

class ConnectionHeadersInterceptor(
    private val connectionSettingsStore: ConnectionSettingsStore,
) : Interceptor {
    private val invalidHeaders = LogThrottle(60_000L)

    override fun intercept(chain: Interceptor.Chain): Response {
        val settings = runBlocking { connectionSettingsStore.settings.first() }
        val request =
            chain
                .request()
                .newBuilder()
                .apply {
                    settings.customHeaders.forEach { header ->
                        if (!header.name.equals(AUTHORIZATION_HEADER, ignoreCase = true)) {
                            if (header.isValidForRequest) header(header.name, header.value) else rejectedHeader()
                        }
                    }
                    if (settings.userAgent.isValidHeaderValue()) {
                        header(USER_AGENT_HEADER, settings.userAgent)
                    } else {
                        rejectedHeader()
                    }
                }.build()
        return chain.proceed(request)
    }

    private fun rejectedHeader() {
        val heldBack = invalidHeaders.pass() ?: return
        Timber.w("A header with an invalid name or value was omitted%s", heldBackNote(heldBack))
    }

    private companion object {
        const val AUTHORIZATION_HEADER = "Authorization"
        const val USER_AGENT_HEADER = "User-Agent"
    }
}
