package org.evoionosp.abstrak.data.network
import java.io.IOException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException
import okhttp3.Interceptor
import okhttp3.Response
import org.evoionosp.abstrak.data.diagnostics.LogThrottle
import org.evoionosp.abstrak.data.diagnostics.causeClasses
import org.evoionosp.abstrak.data.diagnostics.heldBackNote
import timber.log.Timber

/**
 * Logs a request whose secure connection fails: a certificate that isn't trusted, has expired or names another host,
 * or a handshake the server turned down, as when it wants a client certificate. It is an [IOException], which the
 * repositories take for no connection and log only at debug, though no retry fixes it. Only the exception classes,
 * the TLS alert and the connection settings in play are logged; a certificate's names and fingerprint stay out.
 */
internal class TlsFailureLog(
    private val trustsSelfSigned: Boolean,
    private val usesClientCertificate: Boolean,
    private val throttle: LogThrottle = sharedThrottle,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response =
        try {
            chain.proceed(chain.request())
        } catch (exception: IOException) {
            if (exception.isTlsFailure()) log(exception)
            throw exception
        }

    private fun log(exception: IOException) {
        val heldBack = throttle.pass() ?: return
        Timber.w(
            "A secure connection to the server failed: %s%s " +
                "(self-signed certificates trusted: %s, client certificate: %s)%s",
            exception.causeClasses(),
            exception.tlsAlert()?.let { ", $it" }.orEmpty(),
            if (trustsSelfSigned) "yes" else "no",
            if (usesClientCertificate) "yes" else "no",
            heldBackNote(heldBack),
        )
    }

    private companion object {
        /** One for every client, so a page of covers failing together leaves one line. */
        val sharedThrottle = LogThrottle(windowMillis = 60_000L)
        val TLS_ALERT = Regex("""OPENSSL_internal:([A-Z0-9_]+)""")

        fun Throwable.isTlsFailure(): Boolean =
            generateSequence(
                this,
            ) { it.cause }.take(MAX_CAUSES).any { it is SSLException || it is CertificateException }

        /** BoringSSL's reason for a failed handshake, such as `TLSV13_ALERT_CERTIFICATE_REQUIRED`. */
        fun Throwable.tlsAlert(): String? =
            generateSequence(this) { it.cause }
                .take(MAX_CAUSES)
                .firstNotNullOfOrNull { error -> error.message?.let { TLS_ALERT.find(it)?.groupValues?.get(1) } }

        const val MAX_CAUSES = 5
    }
}
