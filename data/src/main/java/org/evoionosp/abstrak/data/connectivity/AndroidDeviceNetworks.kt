package org.evoionosp.abstrak.data.connectivity
import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import org.evoionosp.abstrak.domain.server.localnetwork.DeviceNetworks
import org.evoionosp.abstrak.domain.server.localnetwork.InterfaceAddress
import org.evoionosp.abstrak.domain.server.localnetwork.IpAddress

/**
 * The device's own addresses on every network the app can see, VPNs included, kept current by a network callback from
 * the first read. Under a proxy, which local network protection leaves alone, there are none.
 */
@Singleton
class AndroidDeviceNetworks
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : DeviceNetworks {
        private val connectivityManager: ConnectivityManager
            get() = context.getSystemService(ConnectivityManager::class.java)
        private val linkProperties = ConcurrentHashMap<Network, LinkProperties>()
        private val listening = AtomicBoolean(false)

        private val callback =
            object : ConnectivityManager.NetworkCallback() {
                override fun onLinkPropertiesChanged(
                    network: Network,
                    linkProperties: LinkProperties,
                ) {
                    this@AndroidDeviceNetworks.linkProperties[network] = linkProperties
                }

                override fun onLost(network: Network) {
                    linkProperties.remove(network)
                }
            }

        override fun ownAddresses(): List<InterfaceAddress> {
            val manager = connectivityManager
            if (listening.compareAndSet(false, true)) manager.registerNetworkCallback(EVERY_NETWORK, callback)
            if (manager.defaultProxy != null) return emptyList()
            // until the callback's first answer, the default network
            val networks =
                linkProperties.values.ifEmpty {
                    listOfNotNull(
                        manager.activeNetwork?.let(manager::getLinkProperties),
                    )
                }
            return networks
                .filter { it.httpProxy == null }
                .flatMap { network ->
                    network.linkAddresses.mapNotNull { own ->
                        IpAddress.of(own.address.address)?.let { InterfaceAddress(it, own.prefixLength) }
                    }
                }
        }

        private companion object {
            val EVERY_NETWORK: NetworkRequest =
                NetworkRequest.Builder().removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build()
        }
    }
