package org.evoionosp.abstrak.data.connectivity
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import org.evoionosp.abstrak.domain.connectivity.ConnectivityObserver

@Singleton
class AndroidConnectivityObserver
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : ConnectivityObserver {
        private val connectivityManager: ConnectivityManager
            get() = context.getSystemService(ConnectivityManager::class.java)

        override fun observe(): Flow<Boolean> =
            callbackFlow {
                // the networks that reach the internet, as the callbacks tell them: a network lost can still read as
                // the active one while its loss is told, which would keep a lost connection reading as connected
                val networks = mutableSetOf<Network>()
                val callback =
                    object : ConnectivityManager.NetworkCallback() {
                        override fun onAvailable(network: Network) {
                            networks += network
                            trySend(true)
                        }

                        override fun onLost(network: Network) {
                            networks -= network
                            trySend(networks.isNotEmpty())
                        }

                        override fun onUnavailable() {
                            trySend(false)
                        }
                    }
                trySend(isConnected())
                connectivityManager.registerNetworkCallback(
                    NetworkRequest
                        .Builder()
                        .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        .build(),
                    callback,
                )
                awaitClose {
                    connectivityManager.unregisterNetworkCallback(callback)
                }
            }.conflate()

        override fun isConnected(): Boolean {
            val network = connectivityManager.activeNetwork ?: return false
            val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return false
            return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
    }
