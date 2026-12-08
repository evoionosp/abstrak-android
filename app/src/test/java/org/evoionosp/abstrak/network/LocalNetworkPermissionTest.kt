package org.evoionosp.abstrak.network

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** Android 17 holds back an app's traffic to the local network unless the app has local network access. */
class LocalNetworkPermissionTest {
    @Test
    fun `the app declares local network access, so Android 17 can grant it`() {
        check(manifest.isFile) { "Missing $manifest; run from the :app module directory" }
        val document =
            DocumentBuilderFactory
                .newInstance()
                .apply { isNamespaceAware = true }
                .newDocumentBuilder()
                .parse(manifest)
        val permissions = document.getElementsByTagName("uses-permission")
        val names = (0 until permissions.length).map { (permissions.item(it) as Element).getAttributeNS(ANDROID_NAMESPACE, "name") }
        assertTrue("$names", "android.permission.ACCESS_LOCAL_NETWORK" in names)
    }

    private companion object {
        val manifest = File("src/main/AndroidManifest.xml")
        const val ANDROID_NAMESPACE = "http://schemas.android.com/apk/res/android"
    }
}
