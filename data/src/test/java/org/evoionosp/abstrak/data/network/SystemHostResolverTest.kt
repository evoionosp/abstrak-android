package org.evoionosp.abstrak.data.network
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.server.localnetwork.IpAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemHostResolverTest {
    private val resolver = SystemHostResolver(Dispatchers.Unconfined)

    @Test
    fun `an IP address is itself, and a name resolves through the system`() =
        runTest {
            assertEquals(listOf(IpAddress.parse("192.168.1.10")), resolver.resolve("192.168.1.10"))
            val loopback = setOf(IpAddress.parse("127.0.0.1"), IpAddress.parse("::1"))
            val localhost = resolver.resolve("localhost")
            assertTrue("localhost resolved to $localhost", localhost.isNotEmpty() && localhost.all { it in loopback })
        }

    @Test
    fun `a name that doesn't resolve gives no address`() =
        runTest {
            assertEquals(emptyList<IpAddress>(), resolver.resolve("audiobooks.invalid"))
        }
}
