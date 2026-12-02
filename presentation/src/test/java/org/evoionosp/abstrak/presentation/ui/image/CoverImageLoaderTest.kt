package org.evoionosp.abstrak.presentation.ui.image
import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import coil.ImageLoader
import coil.decode.DataSource
import coil.disk.DiskCache
import coil.request.ImageRequest
import coil.request.SuccessResult
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The app's image loader against a real HTTP server whose covers carry no cache headers, as Audiobookshelf's don't,
 * and which hangs: a cover on the device shows from there, a changed book's cover comes anew, and one that couldn't
 * load is one to load again.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CoverImageLoaderTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val server = MockWebServer()
    private val reloads = CoverReloads()
    private lateinit var loader: ImageLoader

    /** The color of the cover each address answers with; at any other the server hangs. */
    private val covers = mutableMapOf<String, Int>()

    @Before
    fun setUp() {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val color = covers[request.path] ?: return MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)
                    return MockResponse().setBody(Buffer().write(png(color))).addHeader("Content-Type", "image/png")
                }
            }
        server.start()
        val client = OkHttpClient.Builder().readTimeout(HUNG_MILLIS, TimeUnit.MILLISECONDS).build()
        loader =
            coverImageLoader(context, client, reloads)
                .newBuilder()
                .diskCache { DiskCache.Builder().directory(File(context.cacheDir, "covers-test")).build() }
                .build()
    }

    @After
    fun tearDown() {
        loader.diskCache?.clear()
        loader.shutdown()
        server.shutdown()
    }

    @Test
    fun `a cover the device keeps shows from there at once with the server hung, and the server isn't asked`() {
        covers[COVER] = Color.RED
        assertEquals(DataSource.NETWORK, load(COVER).dataSource)
        covers.clear()
        loader.memoryCache?.clear()
        val startedAt = System.nanoTime()
        val result = load(COVER)
        val tookMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
        assertEquals(DataSource.DISK, result.dataSource)
        assertEquals(Color.RED, result.centerPixel())
        assertTrue("took $tookMillis ms", tookMillis < HUNG_MILLIS)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `a book changed on the server has its cover at a new address, which comes from the server again`() {
        covers[COVER] = Color.RED
        load(COVER)
        // the next sync keeps the book's new updatedAt, and its cover's address with it
        covers[CHANGED_COVER] = Color.BLUE
        val changed = load(CHANGED_COVER)
        assertEquals(DataSource.NETWORK, changed.dataSource)
        assertEquals(Color.BLUE, changed.centerPixel())
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `a cover the hung server never sent is drawn instead, and loads again once asked`() {
        val drawnInstead = load(COVER)
        assertEquals(DataSource.MEMORY, drawnInstead.dataSource)
        reloads.reloadFailed()
        assertEquals(1, reloads.round(server.url(COVER).toString()))
    }

    /** Coil finishes a load on the main thread, which runs here only while the test idles it. */
    private fun load(path: String): SuccessResult {
        val request =
            ImageRequest
                .Builder(context)
                .data(CoverArt(url = server.url(path).toString(), title = "Dune", author = "Frank Herbert"))
                .allowHardware(false)
                .build()
        val loading = CoroutineScope(Dispatchers.Default).async { loader.execute(request) }
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(2 * HUNG_MILLIS)
        while (!loading.isCompleted) {
            check(System.nanoTime() < deadline) { "the cover didn't load" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        return runBlocking { loading.await() } as SuccessResult
    }

    private fun SuccessResult.centerPixel(): Int = (drawable as BitmapDrawable).bitmap.let { it.getPixel(it.width / 2, it.height / 2) }

    private fun png(color: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(COVER_PX, COVER_PX, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    private companion object {
        const val COVER = "/api/items/book-1/cover?width=400&format=webp&ts=1"
        const val CHANGED_COVER = "/api/items/book-1/cover?width=400&format=webp&ts=2"
        const val COVER_PX = 40

        /** How long a request to the hung server waits before it's let go. */
        const val HUNG_MILLIS = 3_000L
    }
}
