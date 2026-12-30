package org.evoionosp.abstrak.domain.server.localnetwork

/**
 * What Android 17's local network protection holds back from an app without local network access, as the platform
 * decides it: any destination in the subnet of one of the device's own addresses, the address itself aside, and
 * multicast and broadcast. An IPv4 subnet counts only inside the private ranges, 169.254.0.0/16 and 100.64.0.0/10;
 * an IPv6 subnet counts whatever its range, a global one too. Anything else, a private address behind a router
 * included, goes out as usual, and so does loopback.
 */
object LocalNetwork {
    private val IPV4_LOCAL_RANGES =
        listOf("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "169.254.0.0/16", "100.64.0.0/10").map(IpPrefix::parse)
    private val MULTICAST_AND_BROADCAST = listOf("224.0.0.0/4", "255.255.255.255/32", "ff00::/8").map(IpPrefix::parse)
    private const val MULTICAST_DNS_DOMAIN = "local"

    /** Whether [destination] is on the local network of a device with [ownAddresses]; none: no network to be on. */
    fun covers(
        destination: IpAddress,
        ownAddresses: Collection<InterfaceAddress>,
    ): Boolean {
        if (ownAddresses.isEmpty()) return false
        if (MULTICAST_AND_BROADCAST.any { destination in it }) return true
        return ownAddresses.any { own ->
            own.address != destination && own.subnet.isLocal() && destination in own.subnet
        }
    }

    /** A multicast DNS name, such as `nas.local`: only devices on the local network answer for it. */
    fun isMulticastDnsName(host: String): Boolean =
        host.trimEnd('.').substringAfterLast('.').equals(MULTICAST_DNS_DOMAIN, ignoreCase = true) && '.' in host

    private fun IpPrefix.isLocal(): Boolean = if (isIpv4) IPV4_LOCAL_RANGES.any { this in it } else length > 0
}

/** One of the device's own addresses on a network, with the length of its subnet's prefix: `192.168.1.23/24`. */
data class InterfaceAddress(
    val address: IpAddress,
    val prefixLength: Int,
) {
    val subnet: IpPrefix
        get() = IpPrefix(address, prefixLength)
}
