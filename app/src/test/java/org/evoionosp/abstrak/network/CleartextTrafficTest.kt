package org.evoionosp.abstrak.network

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Test

class CleartextTrafficTest {
    @Test
    fun `the app may reach a server on plain HTTP`() {
        check(manifest.isFile) { "Missing $manifest; run from the :app module directory" }
        val document =
            DocumentBuilderFactory
                .newInstance()
                .apply { isNamespaceAware = true }
                .newDocumentBuilder()
                .parse(manifest)
        val application = document.getElementsByTagName("application").item(0) as org.w3c.dom.Element
        assertEquals("true", application.getAttributeNS(ANDROID_NAMESPACE, "usesCleartextTraffic"))
    }

    private companion object {
        val manifest = File("src/main/AndroidManifest.xml")
        const val ANDROID_NAMESPACE = "http://schemas.android.com/apk/res/android"
    }
}
