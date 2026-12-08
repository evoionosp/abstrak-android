package org.evoionosp.abstrak.domain.server.localnetwork
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IpAddressTest {
    @Test
    fun `an IPv4 address is read from its dotted form`() {
        val address = IpAddress.parse("192.168.1.10")!!
        assertTrue(address.isIpv4)
        assertEquals(IpAddress.of(byteArrayOf(192.toByte(), 168.toByte(), 1, 10)), address)
        assertEquals("0.0.0.0", IpAddress.parse("0.0.0.0").toString())
        assertEquals("255.255.255.255", IpAddress.parse("255.255.255.255").toString())
    }

    @Test
    fun `what isn't a plain IPv4 address is left to the resolver`() {
        listOf(
            "192.168.1",
            "192.168.1.10.5",
            "192.168.1.256",
            "192.168.01.10",
            "192.168..10",
            "192.168.1.+1",
            "١٩٢.168.1.10",
            "nas.example.com",
            "",
        ).forEach { assertNull(it, IpAddress.parse(it)) }
    }

    @Test
    fun `an IPv6 address is read whole, shortened, in brackets, or ending in an IPv4 address`() {
        val full = IpAddress.parse("fd00:0000:0000:0000:0000:0000:0000:0010")
        assertEquals(full, IpAddress.parse("fd00::10"))
        assertEquals(full, IpAddress.parse("[FD00::10]"))
        assertEquals(IpAddress.parse("::"), IpAddress.of(ByteArray(16)))
        assertEquals(IpAddress.parse("0:0:0:0:0:0:0:1"), IpAddress.parse("::1"))
        assertEquals(IpAddress.parse("64:ff9b::c0a8:10a"), IpAddress.parse("64:ff9b::192.168.1.10"))
        assertFalse(IpAddress.parse("fe80::1")!!.isIpv4)
    }

    @Test
    fun `an IPv4-mapped IPv6 address is its IPv4 address`() {
        assertEquals(IpAddress.parse("10.0.0.1"), IpAddress.parse("::ffff:10.0.0.1"))
        assertEquals(IpAddress.parse("10.0.0.1"), IpAddress.parse("::ffff:a00:1"))
        val mapped = ByteArray(10) + byteArrayOf(-1, -1, 10, 0, 0, 1)
        assertEquals(IpAddress.parse("10.0.0.1"), IpAddress.of(mapped))
    }

    @Test
    fun `what isn't a plain IPv6 address is left to the resolver`() {
        listOf(
            "fe80::1%wlan0",
            "fd00:::10",
            "fd00::10::1",
            "1:2:3:4:5:6:7:8:9",
            "1:2:3:4:5:6:7",
            "1::2:3:4:5:6:7:8",
            "fd00::12345",
            "fd00::-1",
            "fd00::g",
            "::192.168.1",
            "192.168.1.10::",
        ).forEach { assertNull(it, IpAddress.parse(it)) }
    }

    @Test
    fun `only 4 or 16 bytes are an address`() {
        assertNull(IpAddress.of(ByteArray(5)))
        assertNotNull(IpAddress.of(ByteArray(4)))
        assertNotNull(IpAddress.of(ByteArray(16)))
    }

    @Test
    fun `a prefix holds the addresses that share its first bits, of its own family`() {
        val subnet = IpPrefix.parse("192.168.1.0/24")
        assertTrue(IpAddress.parse("192.168.1.255")!! in subnet)
        assertFalse(IpAddress.parse("192.168.2.1")!! in subnet)
        assertFalse(IpAddress.parse("::ffff:c0a8:201")!! in subnet)
        assertFalse(IpAddress.parse("c0a8:101::")!! in subnet)
        assertTrue(IpAddress.parse("fd00:1::ffff")!! in IpPrefix.parse("fd00:1::/64"))
        assertTrue(IpAddress.parse("8.8.8.8")!! in IpPrefix.parse("0.0.0.0/0"))
        assertTrue(IpPrefix.parse("10.0.2.0/24") in IpPrefix.parse("10.0.0.0/8"))
        assertFalse(IpPrefix.parse("100.0.0.0/9") in IpPrefix.parse("100.64.0.0/10"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `a prefix can't be longer than its address`() {
        IpPrefix.parse("10.0.0.0/33")
    }
}
