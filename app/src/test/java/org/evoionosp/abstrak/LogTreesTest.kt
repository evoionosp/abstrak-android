package org.evoionosp.abstrak
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import timber.log.Timber

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LogTreesTest {
    @After
    fun uproot() {
        Timber.uprootAll()
        ShadowLog.clear()
    }

    @Test
    fun `debug logcat sanitizes messages and stack traces`() {
        logTrees(debuggable = true, fileTree = fileTree).forEach(Timber::plant)
        Timber.tag("Network").w(
            IllegalStateException("Failed at https://MyNas.local/?token=secret"),
            "Unable to resolve host \"homeNAS\" for reader@example.org",
        )
        val written = ShadowLog.getLogsForTag("Network").joinToString("\n") { it.msg }
        assertTrue("IllegalStateException" in written)
        assertTrue("<server>" in written)
        listOf("MyNas", "homeNAS", "secret", "reader@example.org").forEach { assertFalse(it in written) }
    }

    private val fileTree =
        object : Timber.Tree() {
            override fun log(
                priority: Int,
                tag: String?,
                message: String,
                t: Throwable?,
            ) = Unit
        }

    @Test
    fun `debug builds log to logcat and to the diagnostics file`() {
        val trees = logTrees(debuggable = true, fileTree = fileTree)
        assertEquals(2, trees.size)
        assertTrue(trees[0] is Timber.DebugTree)
        assertSame(fileTree, trees[1])
    }

    @Test
    fun `debug logcat never emits an unstructured certificate exception message`() {
        logTrees(debuggable = true, fileTree = fileTree).forEach(Timber::plant)
        Timber.tag("Playback").d(
            java.io.IOException("source failed", javax.net.ssl.SSLPeerUnverifiedException("PrivateCertificateName rejected")),
            "Player reported a failure",
        )
        val written = ShadowLog.getLogsForTag("Playback").joinToString("\n") { it.msg }
        assertFalse("PrivateCertificateName" in written)
        assertTrue("Player reported a failure" in written)
        assertTrue("SSLPeerUnverifiedException" in written)
    }

    @Test
    fun `release builds log only to the diagnostics file, never to logcat`() {
        assertEquals(listOf(fileTree), logTrees(debuggable = false, fileTree = fileTree))
    }
}
