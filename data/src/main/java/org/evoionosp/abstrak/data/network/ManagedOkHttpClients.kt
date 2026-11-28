package org.evoionosp.abstrak.data.network
import android.content.Context
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.OkHttpClient
import org.evoionosp.abstrak.data.connectivity.OfflineModeState
import org.evoionosp.abstrak.domain.connection.ConnectionSettingsStore
import org.evoionosp.abstrak.domain.connection.model.ConnectionSettings

@Singleton
class ManagedOkHttpClients
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val connectionSettingsStore: ConnectionSettingsStore,
        private val tokenAuthenticator: Lazy<TokenAuthenticator>,
        private val offlineModeState: OfflineModeState,
        @param:Named("io") ioDispatcher: CoroutineDispatcher,
    ) {
        private data class ClientPair(
            val api: OkHttpClient,
            val auth: OkHttpClient,
        )

        private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)

        @Volatile
        private var current: ClientPair? = null

        init {
            scope.launch {
                connectionSettingsStore.settings
                    .distinctUntilChangedBy { it.bypassSsl to it.clientCertificateAlias }
                    .collect { rebuild(it) }
            }
        }

        val apiClient: OkHttpClient
            get() = ensureCurrent().api
        val authClient: OkHttpClient
            get() = ensureCurrent().auth

        /**
         * Calls go through whichever client is current at the time, so whatever caches a Retrofit
         * service or a downloader keeps working across a rebuild, with nothing to invalidate and no
         * second lock taken while this one is held.
         */
        val apiCallFactory: Call.Factory = Call.Factory { request -> apiClient.newCall(request) }

        /** [apiCallFactory] for the unauthenticated client: login and server checks. */
        val authCallFactory: Call.Factory = Call.Factory { request -> authClient.newCall(request) }

        @Synchronized
        private fun ensureCurrent(): ClientPair =
            current ?: rebuild(runBlocking { connectionSettingsStore.settings.first() })

        @Synchronized
        private fun rebuild(settings: ConnectionSettings): ClientPair {
            val pair =
                ClientPair(
                    api =
                        OkHttpProvider.create(
                            authenticator = tokenAuthenticator.get(),
                            connectionSettingsStore = connectionSettingsStore,
                            context = context,
                            settings = settings,
                            isOfflineMode = offlineModeState::awaitIsEnabled,
                        ),
                    auth =
                        OkHttpProvider.create(
                            authenticator = null,
                            connectionSettingsStore = connectionSettingsStore,
                            context = context,
                            settings = settings,
                            isOfflineMode = offlineModeState::awaitIsEnabled,
                        ),
                )
            current = pair
            return pair
        }
    }
