package org.evoionosp.abstrak.data.network
import java.net.InetAddress
import java.net.UnknownHostException
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.server.localnetwork.IpAddress
import org.junit.Assert.assertEquals
import org.junit.Test

class SystemHostResolverTest {
    @Test
    fun `the lookup's IPv4 and IPv6 answers are mapped without using system DNS`() =
        runTest {
            val names = mutableListOf<String>()
            val resolver =
                SystemHostResolver(StandardTestDispatcher(testScheduler)) { host ->
                    names += host
                    arrayOf(
                        InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 1, 10)),
                        InetAddress.getByAddress(ByteArray(16).apply { this[15] = 1 }),
                    )
                }
            assertEquals(listOf(IpAddress.parse("192.168.1.10"), IpAddress.parse("::1")), resolver.resolve("example.org"))
            assertEquals(listOf("example.org"), names)
        }

    @Test
    fun `a name that doesn't resolve gives no address`() =
        runTest {
            val resolver =
                SystemHostResolver(StandardTestDispatcher(testScheduler)) { throw UnknownHostException("not found") }
            assertEquals(emptyList<IpAddress>(), resolver.resolve("audiobooks.invalid"))
        }
}
