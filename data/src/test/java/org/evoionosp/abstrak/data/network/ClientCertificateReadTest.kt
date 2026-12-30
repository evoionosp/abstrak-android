package org.evoionosp.abstrak.data.network
import android.util.Log
import org.evoionosp.abstrak.data.test.CapturingTree
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import timber.log.Timber

class ClientCertificateReadTest {
    private val logged = CapturingTree()

    @Before
    fun plant() {
        Timber.plant(logged)
    }

    @After
    fun uproot() {
        Timber.uproot(logged)
    }

    @Test
    fun `a client certificate that is gone from the phone is a warning, not a silent connection without it`() {
        assertNull(readClientCertificate<String>("private key") { null })
        val warning = logged.entries.single()
        assertEquals(Log.WARN, warning.priority)
        assertEquals("The client certificate's private key isn't there: removed, or the app's access taken back", warning.message)
    }

    @Test
    fun `a client certificate that can't be read is a warning with its cause classes`() {
        val error = IllegalStateException("keystore locked")
        assertNull(readClientCertificate<String>("certificate chain") { throw error })
        val warning = logged.entries.single()
        assertEquals(Log.WARN, warning.priority)
        assertNull(warning.throwable)
        assertTrue("IllegalStateException" in warning.message)
    }

    @Test
    fun `a client certificate that is there logs nothing`() {
        assertEquals("key", readClientCertificate("private key") { "key" })
        assertTrue(logged.entries.isEmpty())
    }
}
