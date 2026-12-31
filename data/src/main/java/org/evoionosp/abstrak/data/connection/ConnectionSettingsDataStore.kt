package org.evoionosp.abstrak.data.connection
import android.content.SharedPreferences
import com.google.gson.Gson
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.evoionosp.abstrak.domain.connection.ConnectionSettingsStore
import org.evoionosp.abstrak.domain.connection.model.ConnectionSettings
import org.evoionosp.abstrak.domain.connection.model.ServerRequestHeader
import org.evoionosp.abstrak.domain.connection.model.sanitizeUserAgent
import org.evoionosp.abstrak.domain.connection.model.sanitizedForStorage
import timber.log.Timber

class ConnectionSettingsDataStore(
    private val preferences: SharedPreferences,
    private val ioDispatcher: CoroutineDispatcher,
    private val gson: Gson = Gson(),
    private val defaultUserAgent: String = defaultUserAgent(),
) : ConnectionSettingsStore {
    private object Keys {
        const val CUSTOM_HEADERS = "custom_headers"
        const val BYPASS_SSL = "bypass_ssl"
        const val CLIENT_CERT_ALIAS = "client_cert_alias"
        const val USER_AGENT = "user_agent"
    }

    private val settingsState = MutableStateFlow(readSettings())
    override val settings: Flow<ConnectionSettings> = settingsState.asStateFlow()
    private val writeLock = Mutex()

    override suspend fun updateCustomHeaders(change: (List<ServerRequestHeader>) -> List<ServerRequestHeader>) {
        val changed =
            write { current ->
                val headers = change(current.customHeaders).sanitizedForStorage()
                putString(Keys.CUSTOM_HEADERS, gson.toJson(headers))
                current.copy(customHeaders = headers)
            }
        Timber.i("Custom headers set: %d", changed.customHeaders.size)
    }

    override suspend fun setBypassSsl(enabled: Boolean) {
        write { current ->
            putBoolean(Keys.BYPASS_SSL, enabled)
            current.copy(bypassSsl = enabled)
        }
        Timber.i("Self-signed certificates trusted: %s", if (enabled) "on" else "off")
    }

    override suspend fun setClientCertificateAlias(alias: String?) {
        val chosen = alias?.takeIf { it.isNotBlank() }
        write { current ->
            if (chosen == null) remove(Keys.CLIENT_CERT_ALIAS) else putString(Keys.CLIENT_CERT_ALIAS, chosen)
            current.copy(clientCertificateAlias = chosen)
        }
        // never the alias: the user named it
        Timber.i("Client certificate %s", if (chosen == null) "removed" else "chosen")
    }

    override suspend fun setUserAgent(userAgent: String) {
        val sanitized = sanitizeUserAgent(userAgent).ifBlank { defaultUserAgent }
        write { current ->
            putString(Keys.USER_AGENT, sanitized)
            current.copy(userAgent = sanitized)
        }
        Timber.i("User agent %s", if (sanitized == defaultUserAgent) "reset" else "changed")
    }

    override suspend fun resetUserAgent() {
        setUserAgent(defaultUserAgent)
    }

    /** One change at a time, off the caller's thread: [change] writes it and returns the settings with it. */
    private suspend fun write(
        change: SharedPreferences.Editor.(ConnectionSettings) -> ConnectionSettings,
    ): ConnectionSettings =
        withContext(ioDispatcher) {
            writeLock.withLock {
                val editor = preferences.edit()
                val changed = editor.change(settingsState.value)
                if (!editor.commit()) Timber.w("A connection setting couldn't be written: it's lost when the app ends")
                settingsState.value = changed
                changed
            }
        }

    private fun readSettings(): ConnectionSettings =
        ConnectionSettings(
            customHeaders = readHeaders(),
            bypassSsl = preferences.getBoolean(Keys.BYPASS_SSL, false),
            clientCertificateAlias = preferences.getString(Keys.CLIENT_CERT_ALIAS, null),
            userAgent =
                sanitizeUserAgent(
                    preferences.getString(Keys.USER_AGENT, null).orEmpty(),
                ).ifBlank { defaultUserAgent },
        )

    private fun readHeaders(): List<ServerRequestHeader> {
        val json = preferences.getString(Keys.CUSTOM_HEADERS, null) ?: return emptyList()
        return try {
            gson.fromJson(json, Array<ServerRequestHeader>::class.java).toList().filter { it.isValidForRequest }
        } catch (exception: RuntimeException) {
            // only the exception's kind: the headers can hold secrets
            Timber.w("The stored custom headers can't be read: %s", exception.javaClass.simpleName)
            emptyList()
        }
    }
}
