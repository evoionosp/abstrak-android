package org.evoionosp.abstrak
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import timber.log.Timber

class LogTreesTest {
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
    fun `release builds log only to the diagnostics file, never to logcat`() {
        assertEquals(listOf(fileTree), logTrees(debuggable = false, fileTree = fileTree))
    }
}
