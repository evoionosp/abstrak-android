package org.evoionosp.abstrak.data.network

import java.security.PrivateKey
import java.security.cert.X509Certificate
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class ClientCertificateKeyManagerTest {
    private val key =
        object : PrivateKey {
            override fun getAlgorithm(): String = "RSA"

            override fun getFormat(): String? = null

            override fun getEncoded(): ByteArray? = null
        }
    private val chain = emptyArray<X509Certificate>()

    @Test
    fun `the certificate picked is offered to a server that asks, with its key and its chain`() {
        val manager = ClientCertificateKeyManager("phone", { key }, { chain })
        assertEquals("phone", manager.chooseClientAlias(null, null, null))
        assertEquals("phone", manager.chooseEngineClientAlias(null, null, null))
        assertArrayEquals(arrayOf("phone"), manager.getClientAliases(null, null))
        assertSame(key, manager.getPrivateKey("phone"))
        assertSame(chain, manager.getCertificateChain("phone"))
    }

    @Test
    fun `without its key or its chain, a server is offered none`() {
        val incomplete =
            listOf(ClientCertificateKeyManager("phone", { null }, { chain }), ClientCertificateKeyManager("phone", { key }, { null }))
        for (manager in incomplete) {
            assertNull(manager.chooseClientAlias(null, null, null))
            assertNull(manager.chooseEngineClientAlias(null, null, null))
            assertNull(manager.getClientAliases(null, null))
        }
    }

    @Test
    fun `it answers for no other certificate, and never as a server`() {
        val manager = ClientCertificateKeyManager("phone", { key }, { chain })
        assertNull(manager.getPrivateKey("another"))
        assertNull(manager.getCertificateChain("another"))
        assertNull(manager.chooseServerAlias(null, null, null))
        assertNull(manager.chooseEngineServerAlias(null, null, null))
        assertNull(manager.getServerAliases(null, null))
    }

    @Test
    fun `the phone's key store is read once, and only when a server asks`() {
        var reads = 0
        val manager =
            ClientCertificateKeyManager(
                "phone",
                {
                    reads++
                    key
                },
                { chain },
            )
        assertEquals(0, reads)
        repeat(3) { manager.chooseClientAlias(null, null, null) }
        assertEquals(1, reads)
    }
}
