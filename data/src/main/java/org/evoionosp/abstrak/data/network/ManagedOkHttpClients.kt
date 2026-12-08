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
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import org.evoionosp.abstrak.data.connectivity.LocalNetworkGate
import org.evoionosp.abstrak.data.connectivity.OfflineModeState
import org.evoionosp.abstrak.domain.connection.ConnectionSettingsStore
import org.evoionosp.abstrak.domain.connection.model.ConnectionSettings
import org.evoionosp.abstrak.domain.server.AskedByUser

@Singleton
class ManagedOkHttpClients
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val connectionSettingsStore: ConnectionSettingsStore,
        private val tokenAuthenticator: Lazy<TokenAuthenticator>,
        private val offlineModeState: OfflineModeState,
        @param:Named("io") ioDispatcher: CoroutineDispatcher,
        private val reachability: ServerReachabilityTracker,
        private val limits: ServerCallLimits,
        private val localNetworkGate: LocalNetworkGate,
    ) {
        /** Both clients, and copies of each limited for the kinds of request it sends ([ServerCallLimits]). */
        private class ClientPair(
            val api: OkHttpClient,
            val auth: OkHttpClient,
            limits: ServerCallLimits,
            coverGate: CoverGate,
        ) {
            /**
             * The API client's settings with a dispatcher of their own, as OkHttp runs 5 requests to a host at a time:
             * covers that hang never hold the API's requests back. While the server is out of reach, they stay on the
             * device ([CoverGate]).
             */
            val covers: OkHttpClient =
                api
                    .newBuilder()
                    .dispatcher(Dispatcher())
                    .apply { interceptors().add(0, coverGate) }
                    .build()
                    .limitedTo(limits.cover)

            /** The API client's settings with a dispatcher of their own too: a stalled stream holds nothing back. */
            val stream: OkHttpClient =
                api
                    .newBuilder()
                    .dispatcher(Dispatcher())
                    .build()
                    .limitedTo(limits.stream)
            private val apiSmall = api.limitedTo(limits.small)
            private val apiLibrarySync = api.limitedTo(limits.librarySync)
            private val apiAsked = api.limitedTo(limits.askedWhileUnreachable)
            private val authSmall = auth.limitedTo(limits.small)
            private val authAsked = auth.limitedTo(limits.askedWhileUnreachable)

            /** [asked]: the user waits on [request] while the server is out of reach. */
            fun apiFor(
                request: Request,
                asked: Boolean,
            ): OkHttpClient {
                val method = request.apiMethod ?: return api
                return when {
                    asked -> apiAsked
                    method.isAnnotationPresent(LibrarySyncCall::class.java) -> apiLibrarySync
                    else -> apiSmall
                }
            }

            fun authFor(
                request: Request,
                asked: Boolean,
            ): OkHttpClient =
                when {
                    request.apiMethod == null -> auth
                    asked -> authAsked
                    else -> authSmall
                }
        }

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
         * Reads the current client on every call, so a cached service or downloader survives a rebuild with
         * nothing to invalidate and no second lock taken while this one is held. A request to the API gets its
         * kind's time limits ([ServerCallLimits]), or one short try when the user waits on it while the server is
         * out of reach; downloads get none on the whole call.
         */
        val apiCallFactory: Call.Factory =
            Call.Factory { request -> ensureCurrent().apiFor(request, askedWhileUnreachable()).newCall(request) }

        /** [apiCallFactory] for the unauthenticated client: login, token refresh and server checks. */
        val authCallFactory: Call.Factory =
            Call.Factory { request -> ensureCurrent().authFor(request, askedWhileUnreachable()).newCall(request) }

        /**
         * Covers, on a client of their own ([ServerCallLimits.cover]), so the API never waits behind images, and from
         * the device only while the server is out of reach.
         */
        val coverCallFactory: Call.Factory = Call.Factory { request -> ensureCurrent().covers.newCall(request) }

        /** Streaming, on a client of its own ([ServerCallLimits.stream]): a stalled stream is let go, to try again. */
        val streamCallFactory: Call.Factory = Call.Factory { request -> ensureCurrent().stream.newCall(request) }

        private fun askedWhileUnreachable(): Boolean = AskedByUser.isCurrent() && reachability.isUnreachable()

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
                            eventListenerFactory = reachability.eventListenerFactory,
                            refusesLocalNetwork = localNetworkGate::refuses,
                        ),
                    auth =
                        OkHttpProvider.create(
                            authenticator = null,
                            connectionSettingsStore = connectionSettingsStore,
                            context = context,
                            settings = settings,
                            isOfflineMode = offlineModeState::awaitIsEnabled,
                            eventListenerFactory = reachability.eventListenerFactory,
                            refusesLocalNetwork = localNetworkGate::refuses,
                        ),
                    limits = limits,
                    coverGate = CoverGate(reachability::isUnreachable),
                )
            current = pair
            return pair
        }
    }
