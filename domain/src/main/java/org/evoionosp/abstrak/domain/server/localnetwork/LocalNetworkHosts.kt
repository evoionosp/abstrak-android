package org.evoionosp.abstrak.domain.server.localnetwork
import java.net.URI
import java.net.URISyntaxException
import javax.inject.Inject

/**
 * Whether a server's host is on the local network ([LocalNetwork]): an IP address in it, a multicast DNS name, or a
 * name that resolves to an address in it.
 */
class LocalNetworkHosts
    @Inject
    constructor(
        private val networks: DeviceNetworks,
        private val resolver: HostResolver,
    ) {
        /** Whether the server at [baseUrl] is on the local network; an address that can't be read isn't. */
        suspend fun isLocalServer(baseUrl: String): Boolean {
            val host =
                try {
                    URI(baseUrl).host
                } catch (_: URISyntaxException) {
                    null
                }
            return host != null && isLocal(host)
        }

        suspend fun isLocal(host: String): Boolean {
            val ownAddresses = networks.ownAddresses()
            if (ownAddresses.isEmpty()) return false
            if (LocalNetwork.isMulticastDnsName(host)) return true
            val addresses = IpAddress.parse(host)?.let(::listOf) ?: resolver.resolve(host)
            return addresses.any { LocalNetwork.covers(it, ownAddresses) }
        }
    }
