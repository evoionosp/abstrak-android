package org.evoionosp.abstrak.domain.server.localnetwork
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.testing.FakeLocalNetworkAccess
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When a launch asks for local network access: signed in to a server on the local network, without access. */
class LocalNetworkLaunchAskTest {
    private val names = mapOf("audiobooks.home.arpa" to listOf(ip("192.168.1.10")), "audiobooks.example.com" to listOf(ip("203.0.113.7")))

    // a phone on Wi-Fi at 192.168.1.23/24
    private val hosts = LocalNetworkHosts(DeviceNetworks { listOf(own("192.168.1.23", 24)) }) { names[it].orEmpty() }

    private fun launchAsk(
        access: FakeLocalNetworkAccess,
        server: String?,
    ) = LocalNetworkLaunchAsk(access, FakeSessionStore(server?.let(::session)), hosts)

    @Test
    fun `a launch signed in to a local server without access asks once`() =
        runTest {
            val access = FakeLocalNetworkAccess(granted = false, mayAskAtLaunch = true)
            val launchAsk = launchAsk(access, "http://192.168.1.10:13378")
            assertTrue(launchAsk.isDue())
            launchAsk.onAsked()
            assertFalse(launchAsk.isDue())
            assertFalse(launchAsk(access, "http://192.168.1.10:13378").isDue())
        }

    @Test
    fun `a server's name that resolves on the local network counts as local`() =
        runTest {
            val access = FakeLocalNetworkAccess(granted = false, mayAskAtLaunch = true)
            assertTrue(launchAsk(access, "https://audiobooks.home.arpa").isDue())
            assertTrue(launchAsk(access, "http://nas.local:13378/audiobookshelf").isDue())
        }

    @Test
    fun `a launch with a public server never asks`() =
        runTest {
            val access = FakeLocalNetworkAccess(granted = false, mayAskAtLaunch = true)
            assertFalse(launchAsk(access, "https://audiobooks.example.com").isDue())
            assertFalse(launchAsk(access, "https://203.0.113.7:443").isDue())
        }

    @Test
    fun `a fresh install doesn't ask at launch, as there's no server yet and the sign-in check asks for itself`() =
        runTest {
            assertFalse(launchAsk(FakeLocalNetworkAccess(granted = false, mayAskAtLaunch = true), server = null).isDue())
        }

    @Test
    fun `with access, or before Android 17, or once Android won't show its dialog, a launch doesn't ask`() =
        runTest {
            // a launch may not ask with access, nor where Android has no such permission
            assertFalse(launchAsk(FakeLocalNetworkAccess(granted = true, mayAskAtLaunch = false), "http://192.168.1.10").isDue())
            val wontAsk = FakeLocalNetworkAccess(granted = false, mayAskAtLaunch = true, androidWontAsk = true)
            assertFalse(launchAsk(wontAsk, "http://192.168.1.10").isDue())
        }

    @Test
    fun `a server address that can't be read isn't local`() =
        runTest {
            assertFalse(launchAsk(FakeLocalNetworkAccess(granted = false, mayAskAtLaunch = true), "http://bad host:13378").isDue())
        }

    private fun session(baseUrl: String) =
        LoginSession(accessToken = "access", refreshToken = "refresh", userId = "user-1", username = "listener", baseUrl = baseUrl)
}
