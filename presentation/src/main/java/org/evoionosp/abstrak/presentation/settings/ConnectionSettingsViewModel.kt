package org.evoionosp.abstrak.presentation.settings
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.connection.ConnectionSettingsStore
import org.evoionosp.abstrak.domain.connection.model.ServerRequestHeader

@HiltViewModel
class ConnectionSettingsViewModel
    @Inject
    constructor(
        private val store: ConnectionSettingsStore,
    ) : ViewModel() {
        /**
         * Null until the stored settings are read, so no default flashes before them: read as the view model is made,
         * from the store's copy in memory, so the page's first frame already has them.
         */
        val uiState: StateFlow<ConnectionSettingsUiState?> =
            store.settings
                .map { settings ->
                    ConnectionSettingsUiState(
                        headers = settings.customHeaders,
                        bypassSsl = settings.bypassSsl,
                        clientCertificateAlias = settings.clientCertificateAlias,
                        userAgent = settings.userAgent,
                    )
                }.stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.Eagerly,
                    initialValue = null,
                )

        fun saveHeader(header: ServerRequestHeader) {
            viewModelScope.launch {
                val current = store.settings.first().customHeaders
                val updated =
                    if (current.any { it.id == header.id }) {
                        current.map { if (it.id == header.id) header else it }
                    } else {
                        current + header
                    }
                store.setCustomHeaders(updated)
            }
        }

        fun removeHeader(id: String) {
            viewModelScope.launch {
                val updated =
                    store.settings
                        .first()
                        .customHeaders
                        .filterNot { it.id == id }
                store.setCustomHeaders(updated)
            }
        }

        fun setBypassSsl(enabled: Boolean) {
            viewModelScope.launch {
                store.setBypassSsl(enabled)
            }
        }

        fun setClientCertificateAlias(alias: String?) {
            viewModelScope.launch {
                store.setClientCertificateAlias(alias)
            }
        }

        fun setUserAgent(userAgent: String) {
            viewModelScope.launch {
                store.setUserAgent(userAgent)
            }
        }

        fun resetUserAgent() {
            viewModelScope.launch {
                store.resetUserAgent()
            }
        }
    }
