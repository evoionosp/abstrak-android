package org.evoionosp.abstrak.data.network
import android.content.Context
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.Dispatcher
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.Request
import org.evoionosp.abstrak.data.connectivity.LocalNetworkGate
import org.evoionosp.abstrak.data.connectivity.OfflineModeState
import org.evoionosp.abstrak.domain.connection.ConnectionSettingsStore
import org.evoionosp.abstrak.domain.connection.model.ConnectionSettings
import org.evoionosp.abstrak.domain.server.AskedByUser
import org.evoionosp.abstrak.domain.session.SessionStore

@Singleton
class ManagedOkHttpClients
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val connectionSettingsStore: ConnectionSettingsStore,
        private val tokenAuthenticator: Lazy<TokenAuthenticator>,
        private val sessionStore: SessionStore,
        private val offlineModeState: OfflineModeState,
        @Named("application_scope") applicationScope: CoroutineScope,
        @Named("io") ioDispatcher: CoroutineDispatcher,
        private val reachability: ServerReachabilityTracker,
        private val limits: ServerCallLimits,
        private val localNetworkGate: LocalNetworkGate,
    ) {
        /** Both clients, and copies of each limited for the kinds of request it sends ([ServerCallLimits]). */
        private class ClientPair(
            val api: OkHttpClient,
            val auth: OkHttpClient,
            private val limits: ServerCallLimits,
            coverGate: CoverGate,
            coverEventListenerFactory: EventListener.Factory,
            sessionToken: SessionTokenInterceptor,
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
                    .eventListenerFactory(coverEventListenerFactory)
                    .apply { interceptors().add(0, coverGate) }
                    .addInterceptor(sessionToken)
                    .build()
                    .limitedTo(limits.cover)

            /** The API client's settings with a dispatcher of their own too: a stalled stream holds nothing back. */
            val stream: OkHttpClient =
                api
                    .newBuilder()
                    .dispatcher(Dispatcher())
                    .addInterceptor(sessionToken)
                    .build()
                    .limitedTo(limits.stream)
            private val apiSmall = api.limitedTo(limits.small)
            private val apiLibrarySync = api.limitedTo(limits.librarySync)
            private val authSmall = auth.limitedTo(limits.small)

            // Short tries don't queue behind background requests on either client.
            private val apiAsked = api.forShortTries(limits.askedWhileUnreachable)
            private val authAsked = auth.forShortTries(limits.askedWhileUnreachable)

            private fun OkHttpClient.forShortTries(limit: CallLimit): OkHttpClient =
                newBuilder().dispatcher(Dispatcher()).build().limitedTo(limit)

            /** [asked]: the user waits on [request] while the server is out of reach. */
            fun newApiCall(
                request: Request,
                asked: Boolean,
            ): Call {
                val method = request.apiMethod ?: return api.newCall(request)
                return when {
                    asked -> {
                        val deadline =
                            System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(limits.askedWhileUnreachable.callMillis)
                        val short =
                            request
                                .newBuilder()
                                .tag(
                                    ShortServerTry::class.java,
                                    ShortServerTry(deadline),
                                ).build()
                        apiAsked.newCall(short)
                    }

                    method.isAnnotationPresent(LibrarySyncCall::class.java) -> {
                        apiLibrarySync.newCall(request)
                    }

                    else -> {
                        apiSmall.newCall(request)
                    }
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

        @Volatile
        private var current: ClientPair? = null

        init {
            applicationScope.launch(ioDispatcher) {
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
            Call.Factory { request -> ensureCurrent().newApiCall(request, askedWhileUnreachable()) }

        /** [apiCallFactory] for the unauthenticated client: login, token refresh and server checks. */
        val authCallFactory: Call.Factory =
            Call.Factory { request -> ensureCurrent().authFor(request, askedWhileUnreachable()).newCall(request) }

        /**
         * Covers, on a client of their own ([ServerCallLimits.cover]), so the API never waits behind images, and from
         * the device only while the server is out of reach. They go out with the session's access token.
         */
        val coverCallFactory: Call.Factory = Call.Factory { request -> ensureCurrent().covers.newCall(request) }

        /**
         * Streaming, on a client of its own ([ServerCallLimits.stream]): a stalled stream is let go, to try again. Its
         * requests go out with the session's access token.
         */
        val streamCallFactory: Call.Factory = Call.Factory { request -> ensureCurrent().stream.newCall(request) }

        private fun askedWhileUnreachable(): Boolean = AskedByUser.needsShortTry(reachability)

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
                    coverEventListenerFactory = reachability.coverEventListenerFactory,
                    sessionToken = SessionTokenInterceptor(sessionStore),
                )
            current = pair
            return pair
        }
    }
