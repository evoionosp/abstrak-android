package org.evoionosp.abstrak.domain.server.localnetwork
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalNetworkHostsTest {
    private val names =
        mapOf(
            "audiobooks.home.arpa" to listOf(ip("192.168.1.10")),
            "audiobooks.example.com" to listOf(ip("203.0.113.7")),
            "dual.example.com" to listOf(ip("203.0.113.7"), ip("fd00:1::10")),
        )
    private val resolved = mutableListOf<String>()
    private val resolver = HostResolver { host -> names[host].orEmpty().also { resolved += host } }
    private var ownAddresses = listOf(own("192.168.1.23", 24), own("fd00:1::23", 64))
    private val hosts = LocalNetworkHosts(DeviceNetworks { ownAddresses }, resolver)

    @Test
    fun `an IP address is judged as it is, without resolving`() =
        runTest {
            assertTrue(hosts.isLocal("192.168.1.10"))
            assertTrue(hosts.isLocal("fd00:1::10"))
            assertFalse(hosts.isLocal("203.0.113.7"))
            assertEquals(emptyList<String>(), resolved)
        }

    @Test
    fun `a multicast DNS name is local without resolving, as resolving it may itself be held back`() =
        runTest {
            assertTrue(hosts.isLocal("nas.local"))
            assertEquals(emptyList<String>(), resolved)
        }

    @Test
    fun `a name is local when it resolves to a local address`() =
        runTest {
            assertTrue(hosts.isLocal("audiobooks.home.arpa"))
            assertTrue(hosts.isLocal("dual.example.com"))
        }

    @Test
    fun `a name that resolves to public addresses, or doesn't resolve, isn't`() =
        runTest {
            assertFalse(hosts.isLocal("audiobooks.example.com"))
            assertFalse(hosts.isLocal("gone.example.com"))
            assertEquals(listOf("audiobooks.example.com", "gone.example.com"), resolved)
        }

    @Test
    fun `without a network to be on, as under a proxy, nothing is local and nothing is resolved`() =
        runTest {
            ownAddresses = emptyList()
            assertFalse(hosts.isLocal("192.168.1.10"))
            assertFalse(hosts.isLocal("nas.local"))
            assertFalse(hosts.isLocal("audiobooks.home.arpa"))
            assertEquals(emptyList<String>(), resolved)
        }
}
