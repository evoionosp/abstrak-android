package org.evoionosp.abstrak.data.diagnostics
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import javax.net.ssl.SSLPeerUnverifiedException
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.data.auth.remote.api.LoginServiceFactory
import org.evoionosp.abstrak.data.auth.repository.AuthRepositoryImpl
import org.evoionosp.abstrak.data.network.readClientCertificate
import org.evoionosp.abstrak.data.server.remote.api.ServerCheckServiceFactory
import org.evoionosp.abstrak.data.server.repository.ServerRepositoryImpl
import org.evoionosp.abstrak.data.test.CapturingTree
import org.evoionosp.abstrak.data.test.FakeConnectivityObserver
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import timber.log.Timber

class PrivateFailureLogTest {
    @get:Rule
    val folder = TemporaryFolder()

    @After
    fun uproot() {
        Timber.uprootAll()
    }

    @Test
    fun `server checks log only failure classes online and offline`() =
        runTest {
            val log = DiagnosticsLog(DiagnosticsFiles(folder.newFolder("no_backup"), folder.newFolder("cache")))
            val captured = CapturingTree()
            Timber.plant(DiagnosticsFileTree(log), captured)
            val factory = mockk<ServerCheckServiceFactory>()
            every { factory.create(any()) } throws
                IOException("private connection detail", SSLPeerUnverifiedException("private certificate detail"))
            for (online in listOf(true, false)) {
                val repository =
                    ServerRepositoryImpl(factory, FakeConnectivityObserver(online), StandardTestDispatcher(testScheduler))
                repository.ping("https://example.org/")
                repository.getStatus("https://example.org/")
                repository.healthCheck("https://example.org/")
            }
            assertTrue(captured.entries.isNotEmpty())
            captured.entries.forEach {
                assertNull(it.throwable)
                assertTrue("IOException caused by SSLPeerUnverifiedException" in it.message)
                assertFalse("private" in it.message)
            }
            val written = log.read()
            assertTrue("SSLPeerUnverifiedException" in written)
            assertFalse("private" in written)
        }

    @Test
    fun `sign-in and refresh log only connection failure classes`() =
        runTest {
            val captured = CapturingTree()
            Timber.plant(captured)
            val factory = mockk<LoginServiceFactory>()
            every { factory.create(any()) } throws SSLPeerUnverifiedException("CN=homeNAS, O=FamilyCertificate")
            for (online in listOf(true, false)) {
                val repository = AuthRepositoryImpl(factory, FakeConnectivityObserver(online), StandardTestDispatcher(testScheduler))
                repository.login("https://example.org/", "test-reader", "test-password")
                repository.refreshSession("https://example.org/", "test-refresh-token")
            }
            assertTrue(captured.entries.isNotEmpty())
            captured.entries.forEach {
                assertNull(it.throwable)
                assertTrue("SSLPeerUnverifiedException" in it.message)
                assertFalse("homeNAS" in it.message)
                assertFalse("FamilyCertificate" in it.message)
            }
        }

    @Test
    fun `keychain failures keep their classes but never their alias in diagnostics`() {
        val log = DiagnosticsLog(DiagnosticsFiles(folder.newFolder("no_backup"), folder.newFolder("cache")))
        Timber.plant(DiagnosticsFileTree(log))
        assertNull(
            readClientCertificate<String>("private key") {
                throw IllegalStateException("Alias FamilyCertificate unavailable", IOException("alias FamilyCertificate"))
            },
        )
        val written = log.read()
        assertTrue("IllegalStateException caused by IOException" in written)
        assertFalse("FamilyCertificate" in written)
    }
}
