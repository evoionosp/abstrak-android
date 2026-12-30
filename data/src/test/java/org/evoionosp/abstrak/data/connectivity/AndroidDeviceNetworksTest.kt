package org.evoionosp.abstrak.data.connectivity
import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkAddress
import android.net.LinkProperties
import android.net.Network
import android.net.ProxyInfo
import androidx.test.core.app.ApplicationProvider
import java.net.InetAddress
import org.evoionosp.abstrak.domain.server.localnetwork.InterfaceAddress
import org.evoionosp.abstrak.domain.server.localnetwork.IpAddress
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetwork

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AndroidDeviceNetworksTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val connectivityManager = context.getSystemService(ConnectivityManager::class.java)
    private val networks = AndroidDeviceNetworks(context)
    private val wifi = ShadowNetwork.newInstance(101)
    private val vpn = ShadowNetwork.newInstance(102)

    @Test
    fun `before the callback answers, the default network's addresses count`() {
        val default = requireNotNull(connectivityManager.activeNetwork)
        shadowOf(connectivityManager).setLinkProperties(default, linkProperties("192.168.1.23/24", "fe80::1234/64"))
        assertEquals(listOf(own("192.168.1.23", 24), own("fe80::1234", 64)), networks.ownAddresses())
    }

    @Test
    fun `every network the callback reports counts, a VPN too, until it's lost`() {
        networks.ownAddresses()
        report(wifi, linkProperties("192.168.1.23/24"))
        report(vpn, linkProperties("10.8.0.2/24"))
        assertEquals(setOf(own("192.168.1.23", 24), own("10.8.0.2", 24)), networks.ownAddresses().toSet())
        callback().onLost(vpn)
        assertEquals(listOf(own("192.168.1.23", 24)), networks.ownAddresses())
    }

    @Test
    fun `a network whose traffic goes through a proxy has none, and a proxy for all of them leaves none at all`() {
        networks.ownAddresses()
        report(wifi, linkProperties("192.168.1.23/24").apply { httpProxy = ProxyInfo.buildDirectProxy("proxy.lan", 3128) })
        report(vpn, linkProperties("10.8.0.2/24"))
        assertEquals(listOf(own("10.8.0.2", 24)), networks.ownAddresses())
        shadowOf(connectivityManager).setProxyForNetwork(null, ProxyInfo.buildDirectProxy("proxy.lan", 3128))
        assertEquals(emptyList<InterfaceAddress>(), networks.ownAddresses())
    }

    @Test
    fun `the callback is registered once`() {
        networks.ownAddresses()
        networks.ownAddresses()
        assertEquals(1, shadowOf(connectivityManager).networkCallbacks.size)
    }

    private fun report(
        network: Network,
        linkProperties: LinkProperties,
    ) = callback().onLinkPropertiesChanged(network, linkProperties)

    private fun callback(): ConnectivityManager.NetworkCallback = shadowOf(connectivityManager).networkCallbacks.single()

    private fun linkProperties(vararg addresses: String): LinkProperties =
        LinkProperties().apply {
            setLinkAddresses(
                addresses.map { address ->
                    val (host, length) = address.split('/')
                    // the constructor isn't in the SDK's public API, but it's there
                    LinkAddress::class.java
                        .getConstructor(InetAddress::class.java, Int::class.javaPrimitiveType)
                        .newInstance(InetAddress.getByName(host), length.toInt())
                },
            )
        }

    private fun own(
        address: String,
        prefixLength: Int,
    ) = InterfaceAddress(IpAddress.parse(address)!!, prefixLength)
}
