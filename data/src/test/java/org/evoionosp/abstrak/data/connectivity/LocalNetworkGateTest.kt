package org.evoionosp.abstrak.data.connectivity
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.evoionosp.abstrak.data.test.CapturingTree
import org.evoionosp.abstrak.data.test.localNetworkGate
import org.evoionosp.abstrak.data.test.localNetworkStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import timber.log.Timber

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LocalNetworkGateTest {
    private val store = localNetworkStore()
    private var granted = false
    private val logged = CapturingTree().also(Timber::plant)

    @After
    fun tearDown() {
        Timber.uproot(logged)
    }

    @Test
    fun `before Android 17 nothing is turned away and nothing is asked`() =
        runBlocking {
            val gate = localNetworkGate(permissionExists = false, granted = { true }, store = store)
            assertFalse(gate.refuses("192.168.1.10"))
            assertFalse(gate.refuses("audiobooks.home.arpa"))
            assertTrue(gate.granted.value)
            assertFalse(gate.refusing.value)
            assertFalse(gate.mayAskAtLaunch())
            assertFalse(gate.androidWontAsk.first())
        }

    @Test
    fun `without access, a host on the local network is turned away and one elsewhere isn't`() {
        val gate = localNetworkGate(granted = { granted })
        assertTrue(gate.refuses("192.168.1.10"))
        assertTrue(gate.refuses("audiobooks.home.arpa"))
        assertTrue(gate.refuses("nas.local"))
        assertTrue(gate.refusing.value)
        assertFalse(gate.refuses("203.0.113.7"))
        assertFalse(gate.refusing.value)
        assertFalse(gate.granted.value)
    }

    @Test
    fun `once granted, nothing is turned away, and the refusals end`() {
        val gate = localNetworkGate(granted = { granted })
        assertTrue(gate.refuses("192.168.1.10"))
        granted = true
        assertFalse(gate.refuses("192.168.1.10"))
        assertFalse(gate.refusing.value)
        assertTrue(gate.granted.value)
    }

    @Test
    fun `a recheck reads the permission again, and a grant ends the refusals at once`() {
        val gate = localNetworkGate(granted = { granted })
        gate.refuses("192.168.1.10")
        gate.recheck()
        assertTrue(gate.refusing.value)
        assertFalse(gate.granted.value)
        granted = true
        gate.recheck()
        assertFalse(gate.refusing.value)
        assertTrue(gate.granted.value)
    }

    @Test
    fun `refusals leave a line as they start and end, naming no host`() {
        val gate = localNetworkGate(granted = { granted })
        repeat(3) { gate.refuses("192.168.1.10") }
        granted = true
        gate.refuses("192.168.1.10")
        assertEquals(
            listOf("Requests to the server need local network access", "Requests to the server go out again"),
            logged.entries.filter { it.priority == Log.INFO }.map { it.message },
        )
    }

    @Test
    fun `on Android 17 a launch may ask once while access is missing, and again after access was granted and taken away`() =
        runBlocking {
            assertTrue(localNetworkGate(granted = { granted }, store = store).mayAskAtLaunch())
            localNetworkGate(granted = { granted }, store = store).onAskedAtLaunch()
            // the next launch reads what this one stored
            assertFalse(localNetworkGate(granted = { granted }, store = store).mayAskAtLaunch())
            granted = true
            val withAccess = localNetworkGate(granted = { granted }, store = store)
            assertFalse(withAccess.mayAskAtLaunch())
            granted = false
            awaitForgotten { localNetworkGate(granted = { granted }, store = store).mayAskAtLaunch() }
        }

    @Test
    fun `Android's answer that it won't ask again holds across launches, until access is granted`() =
        runBlocking {
            localNetworkGate(granted = { granted }, store = store).setAndroidWontAsk(true)
            val nextLaunch = localNetworkGate(granted = { granted }, store = store)
            assertTrue(nextLaunch.androidWontAsk.first())
            granted = true
            nextLaunch.recheck()
            assertFalse(nextLaunch.androidWontAsk.first())
            granted = false
            awaitForgotten { !localNetworkGate(granted = { granted }, store = store).androidWontAsk.first() }
        }

    @Test
    fun `an answer that Android will ask again is stored as such`() =
        runBlocking {
            val gate = localNetworkGate(granted = { granted }, store = store)
            gate.setAndroidWontAsk(true)
            gate.setAndroidWontAsk(false)
            assertFalse(localNetworkGate(granted = { granted }, store = store).androidWontAsk.first())
        }

    @Test
    fun `answers that can't be read or forgotten are warnings, and count as none`() =
        runBlocking {
            val failing =
                object : DataStore<Preferences> {
                    override val data = flow<Preferences> { throw IOException("disk") }

                    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                        throw IOException("disk")
                }
            val gate = localNetworkGate(granted = { granted }, store = failing)
            assertFalse(gate.androidWontAsk.first())
            granted = true
            gate.recheck()
            assertTrue(gate.granted.value)
            assertEquals(
                listOf("Reading Android's local network answers failed", "Forgetting Android's local network answers failed"),
                logged.entries.filter { it.priority == Log.WARN }.map { it.message.lines().first() },
            )
        }

    /** The gate forgets Android's answers in the background once access is granted: waits for [forgotten], 5 s at most. */
    private suspend fun awaitForgotten(forgotten: suspend () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!forgotten()) {
            check(System.currentTimeMillis() < deadline) { "Android's answers weren't forgotten" }
            delay(20)
        }
    }
}
