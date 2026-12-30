package org.evoionosp.abstrak.playback
import android.graphics.Bitmap
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.ExecutionException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The session's artwork comes from the device's copy of the cover, and from the server only while it can be asked. */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CoverBitmapLoaderTest {
    private val cover = Uri.parse("https://abs.example.com/api/items/book-1/cover?width=400&format=webp&ts=1")
    private val onDevice = mutableMapOf<String, ByteArray>()
    private val readFromDevice = mutableListOf<String>()
    private var mayAskServer = true
    private val server = FakeServerLoader()
    private val loader =
        CoverBitmapLoader(
            scope = CoroutineScope(Dispatchers.Unconfined),
            onDevice = { url ->
                readFromDevice += url
                onDevice[url]
            },
            mayAskServer = { mayAskServer },
            fromServer = server,
        )

    @Test
    fun `a cover the device keeps is the artwork, and the server isn't asked, online and in reach as it is`() {
        onDevice[cover.toString()] = byteArrayOf(1, 2, 3)
        assertSame(server.bitmap, Futures.getDone(loader.loadBitmap(cover)))
        assertEquals(1, server.decoded.size)
        assertTrue(server.asked.isEmpty())
    }

    @Test
    fun `with no copy on the device, the server isn't asked while offline or out of reach, and is once it can be`() {
        mayAskServer = false
        val failed = loader.loadBitmap(cover)
        val failure = runCatching { Futures.getDone(failed) }.exceptionOrNull()
        assertTrue("$failure", (failure as? ExecutionException)?.cause is CoverNotOnDeviceException)
        assertTrue(server.asked.isEmpty())
        mayAskServer = true
        assertSame(server.bitmap, Futures.getDone(loader.loadBitmap(cover)))
        assertEquals("a failed load isn't kept", listOf(cover), server.asked)
    }

    @Test
    fun `the cover loaded last is kept for the next ask`() {
        onDevice[cover.toString()] = byteArrayOf(1, 2, 3)
        val first = loader.loadBitmap(cover)
        assertSame(first, loader.loadBitmap(cover))
        assertEquals(1, readFromDevice.size)
    }

    private class FakeServerLoader : BitmapLoader {
        val bitmap: Bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        val asked = mutableListOf<Uri>()
        val decoded = mutableListOf<ByteArray>()

        override fun supportsMimeType(mimeType: String): Boolean = true

        override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> {
            decoded += data
            return Futures.immediateFuture(bitmap)
        }

        override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> {
            asked += uri
            return Futures.immediateFuture(bitmap)
        }
    }
}
