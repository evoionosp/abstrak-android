package org.evoionosp.abstrak.presentation.ui.image
import android.content.Context
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import coil.decode.DataSource
import coil.intercept.Interceptor
import coil.network.HttpException
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.ImageResult
import coil.request.SuccessResult
import coil.size.Size
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.test.runTest
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.evoionosp.abstrak.presentation.testing.CapturingTree
import org.evoionosp.abstrak.presentation.ui.book.bookCoverBackdropRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import timber.log.Timber

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CoverArtInterceptorTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val cover = CoverArt(url = "https://abs.example/api/items/li_1/cover", title = "Dune", author = "Frank Herbert")

    @Test
    fun `a cover load that is cancelled stays cancelled, with no generated cover in its place`() =
        runTest {
            val cancelled = CancellationException("the cover left the screen")
            val thrown =
                try {
                    CoverArtInterceptor(CoverReloads()).intercept(chain { throw cancelled })
                    null
                } catch (e: CancellationException) {
                    e
                }
            assertSame(cancelled, thrown)
        }

    @Test
    fun `a cover that can't be loaded is drawn instead`() =
        runTest {
            val result = CoverArtInterceptor(CoverReloads()).intercept(chain { throw IOException("unreachable") })
            assertTrue(result is SuccessResult)
            assertEquals(DataSource.MEMORY, (result as SuccessResult).dataSource)
        }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `a cover drawn for a book without a title or an author carries the words shown in their place`() =
        runTest {
            val request = ImageRequest.Builder(context).data(CoverArt(url = "", title = null, author = null)).build()
            val drawn = CoverArtInterceptor(CoverReloads()).intercept(chain(request) { error("nothing to load") })
            val bitmap = (drawn.drawable as BitmapDrawable).bitmap
            assertTrue(bitmap.sameAs(generateCoverBitmap("Untitled", "Unknown Author")))
            assertFalse(bitmap.sameAs(generateCoverBitmap("Untitled", "")))
        }

    @Test
    fun `a cover that couldn't load for want of the server loads again later, and one turned down or loaded doesn't`() =
        runTest {
            val reloads = CoverReloads()
            val interceptor = CoverArtInterceptor(reloads)
            interceptor.intercept(chain { throw IOException("timeout") })
            reloads.reloadFailed()
            assertEquals(1, reloads.round(cover.url))
            interceptor.intercept(chain { throw IllegalStateException("not an image") })
            reloads.reloadFailed()
            assertEquals(1, reloads.round(cover.url))
            interceptor.intercept(chain { throw IOException("timeout") })
            interceptor.intercept(chain { request -> SuccessResult(ColorDrawable(), request, DataSource.NETWORK) })
            reloads.reloadFailed()
            assertEquals(1, reloads.round(cover.url))
        }

    @Test
    fun `the backdrop's blur of a cover drawn instead keeps none of its title, and the cover itself stays whole`() =
        runTest {
            val interceptor = CoverArtInterceptor(CoverReloads())
            val backdrop = bookCoverBackdropRequest(context, cover)
            val blurred = interceptor.intercept(chain(backdrop) { throw notLoaded(404) }).drawable!!
            assertEquals(listOf(12, 12), listOf(blurred.intrinsicWidth, blurred.intrinsicHeight))
            val whole = interceptor.intercept(chain { throw notLoaded(404) }).drawable!!
            assertEquals(listOf(600, 600), listOf(whole.intrinsicWidth, whole.intrinsicHeight))
        }

    @Test
    fun `a book without a cover leaves nothing in the diagnostics, and a cover turned down a line with its status`() =
        runTest {
            val logged = CapturingTree()
            Timber.plant(logged)
            try {
                val interceptor = CoverArtInterceptor(CoverReloads())
                interceptor.intercept(chain { throw notLoaded(404) })
                // the reads that keep to the device's copy find none either
                val onDevice =
                    ImageRequest
                        .Builder(context)
                        .data(cover)
                        .networkCachePolicy(CachePolicy.DISABLED)
                        .build()
                interceptor.intercept(chain(onDevice) { throw notLoaded(504) })
                assertEquals(listOf(Log.DEBUG, Log.DEBUG), logged.entries.map { it.priority })
                logged.entries.clear()
                interceptor.intercept(chain { throw notLoaded(504) })
                val line = logged.entries.single()
                assertEquals(Log.WARN to "Loading a cover failed: HTTP 504", line.priority to line.message)
                assertNull(line.throwable)
            } finally {
                Timber.uproot(logged)
            }
        }

    private fun notLoaded(status: Int) =
        HttpException(
            Response
                .Builder()
                .request(Request.Builder().url(cover.url).build())
                .protocol(Protocol.HTTP_1_1)
                .code(status)
                .message("")
                .build(),
        )

    private fun chain(
        request: ImageRequest = ImageRequest.Builder(context).data(cover).build(),
        answer: suspend (ImageRequest) -> ImageResult,
    ): Interceptor.Chain =
        object : Interceptor.Chain {
            override val request: ImageRequest = request
            override val size: Size = Size.ORIGINAL

            override fun withRequest(request: ImageRequest): Interceptor.Chain = this

            override fun withSize(size: Size): Interceptor.Chain = this

            override suspend fun proceed(request: ImageRequest): ImageResult = answer(request)
        }
}
