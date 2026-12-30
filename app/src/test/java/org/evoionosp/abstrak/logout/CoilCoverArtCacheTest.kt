package org.evoionosp.abstrak.logout
import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import coil.imageLoader
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The covers the app showed, as Coil's disk cache keeps them under their addresses. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class CoilCoverArtCacheTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val coverUrl = "https://example.com/api/items/book-1/cover"

    @After
    fun tearDown() {
        context.imageLoader.diskCache?.clear()
    }

    @Test
    fun `a cover the image cache holds is read from the device`() =
        runTest {
            val cover = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3)
            val diskCache = context.imageLoader.diskCache!!
            val editor = diskCache.openEditor(coverUrl)!!
            diskCache.fileSystem.write(editor.data) { write(cover) }
            editor.commit()
            assertArrayEquals(cover, CoilCoverArtCache(context, UnconfinedTestDispatcher(testScheduler)).cachedCover(coverUrl))
        }

    @Test
    fun `without a copy on the device there's no cover`() =
        runTest {
            val cache = CoilCoverArtCache(context, UnconfinedTestDispatcher(testScheduler))
            assertNull(cache.cachedCover(coverUrl))
            assertNull(cache.cachedCover(""))
        }
}
