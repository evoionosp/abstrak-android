package org.evoionosp.abstrak.domain.server.localnetwork
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The platform's own rule, as the connectivity module of Android 17 applies it and an emulator showed it. */
class LocalNetworkTest {
    private val phoneOnWifi =
        listOf(
            own("192.168.1.23", 24),
            own("fe80::1234", 64),
            own("fd00:1::23", 64),
            own("2001:db8:1::23", 64),
        )

    @Test
    fun `a private address on the phone's own subnet is local`() {
        assertTrue(local("192.168.1.10"))
        assertTrue(local("192.168.1.255"))
    }

    @Test
    fun `a private address behind a router goes out as usual`() {
        assertFalse(local("192.168.2.10"))
        assertFalse(local("10.1.2.3"))
        assertFalse(local("172.16.0.10"))
    }

    @Test
    fun `each IPv4 range counts when it's the phone's subnet`() {
        assertTrue(LocalNetwork.covers(ip("10.0.2.2"), listOf(own("10.0.2.15", 24))))
        assertTrue(LocalNetwork.covers(ip("172.20.1.1"), listOf(own("172.20.0.5", 16))))
        assertTrue(LocalNetwork.covers(ip("169.254.3.3"), listOf(own("169.254.10.10", 16))))
        assertTrue(LocalNetwork.covers(ip("100.64.5.9"), listOf(own("100.64.5.5", 24))))
    }

    @Test
    fun `a public IPv4 subnet isn't local, and neither are the peers of a VPN's single address`() {
        assertFalse(LocalNetwork.covers(ip("203.0.113.9"), listOf(own("203.0.113.5", 24))))
        assertFalse(LocalNetwork.covers(ip("100.90.1.1"), listOf(own("100.101.102.103", 32))))
        assertFalse(LocalNetwork.covers(ip("100.10.0.1"), listOf(own("100.10.0.2", 9))))
    }

    @Test
    fun `an IPv6 address on one of the phone's subnets is local, a global one too`() {
        assertTrue(local("fe80::abcd"))
        assertTrue(local("fd00:1::10"))
        assertTrue(local("2001:db8:1::10"))
    }

    @Test
    fun `an IPv6 address on another subnet goes out as usual`() {
        assertFalse(local("fd00:2::10"))
        assertFalse(local("2001:db8:2::10"))
        assertFalse(LocalNetwork.covers(ip("2001:db8:2::10"), listOf(own("2001:db8:1::23", 0))))
    }

    @Test
    fun `multicast and broadcast are local`() {
        assertTrue(local("224.0.0.251"))
        assertTrue(local("239.255.255.250"))
        assertTrue(local("255.255.255.255"))
        assertTrue(local("ff02::fb"))
    }

    @Test
    fun `loopback, the phone's own address and the internet aren't`() {
        assertFalse(local("127.0.0.1"))
        assertFalse(local("::1"))
        assertFalse(local("192.168.1.23"))
        assertFalse(local("1.1.1.1"))
        assertFalse(local("2606:4700::1111"))
    }

    @Test
    fun `without a network nothing is local, multicast included`() {
        assertFalse(LocalNetwork.covers(ip("192.168.1.10"), emptyList()))
        assertFalse(LocalNetwork.covers(ip("224.0.0.251"), emptyList()))
    }

    @Test
    fun `a multicast DNS name ends in local`() {
        assertTrue(LocalNetwork.isMulticastDnsName("nas.local"))
        assertTrue(LocalNetwork.isMulticastDnsName("Audiobooks.LOCAL."))
        assertFalse(LocalNetwork.isMulticastDnsName("local"))
        assertFalse(LocalNetwork.isMulticastDnsName("local.example.com"))
        assertFalse(LocalNetwork.isMulticastDnsName("nas.localhost"))
    }

    private fun local(address: String): Boolean = LocalNetwork.covers(ip(address), phoneOnWifi)
}

internal fun ip(text: String): IpAddress = requireNotNull(IpAddress.parse(text)) { text }

internal fun own(
    address: String,
    prefixLength: Int,
): InterfaceAddress = InterfaceAddress(ip(address), prefixLength)
