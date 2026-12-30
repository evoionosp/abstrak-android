package org.evoionosp.abstrak.data.connection
import android.content.SharedPreferences
import androidx.core.content.edit
import com.google.gson.Gson
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.evoionosp.abstrak.domain.connection.ConnectionSettingsStore
import org.evoionosp.abstrak.domain.connection.model.ConnectionSettings
import org.evoionosp.abstrak.domain.connection.model.ServerRequestHeader
import org.evoionosp.abstrak.domain.connection.model.sanitizeUserAgent
import org.evoionosp.abstrak.domain.connection.model.sanitizedForStorage
import timber.log.Timber

class ConnectionSettingsDataStore(
    private val preferences: SharedPreferences,
    private val gson: Gson = Gson(),
    private val defaultUserAgent: String = defaultUserAgent(),
) : ConnectionSettingsStore {
    private object Keys {
        const val CUSTOM_HEADERS = "custom_headers"
        const val BYPASS_SSL = "bypass_ssl"
        const val CLIENT_CERT_ALIAS = "client_cert_alias"
        const val USER_AGENT = "user_agent"
    }

    private val settingsState by lazy { MutableStateFlow(readSettings()) }
    override val settings: Flow<ConnectionSettings> = settingsState.asStateFlow()

    override suspend fun setCustomHeaders(headers: List<ServerRequestHeader>) {
        val sanitized = headers.sanitizedForStorage()
        preferences.edit(commit = true) {
            putString(Keys.CUSTOM_HEADERS, gson.toJson(sanitized))
        }
        settingsState.value = settingsState.value.copy(customHeaders = sanitized)
        Timber.i("Custom headers set: %d", sanitized.size)
    }

    override suspend fun setBypassSsl(enabled: Boolean) {
        preferences.edit(commit = true) {
            putBoolean(Keys.BYPASS_SSL, enabled)
        }
        settingsState.value = settingsState.value.copy(bypassSsl = enabled)
        Timber.i("Self-signed certificates trusted: %s", if (enabled) "on" else "off")
    }

    override suspend fun setClientCertificateAlias(alias: String?) {
        preferences.edit(commit = true) {
            if (alias.isNullOrBlank()) {
                remove(Keys.CLIENT_CERT_ALIAS)
            } else {
                putString(Keys.CLIENT_CERT_ALIAS, alias)
            }
        }
        settingsState.value = settingsState.value.copy(clientCertificateAlias = alias?.takeIf { it.isNotBlank() })
        // never the alias: the user named it
        Timber.i("Client certificate %s", if (alias.isNullOrBlank()) "removed" else "chosen")
    }

    override suspend fun setUserAgent(userAgent: String) {
        val sanitized = sanitizeUserAgent(userAgent).ifBlank { defaultUserAgent }
        preferences.edit(commit = true) {
            putString(Keys.USER_AGENT, sanitized)
        }
        settingsState.value = settingsState.value.copy(userAgent = sanitized)
        Timber.i("User agent %s", if (sanitized == defaultUserAgent) "reset" else "changed")
    }

    override suspend fun resetUserAgent() {
        setUserAgent(defaultUserAgent)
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
