package org.evoionosp.abstrak.presentation.ui.image
import android.content.Context
import android.graphics.drawable.ColorDrawable
import androidx.test.core.app.ApplicationProvider
import coil.decode.DataSource
import coil.intercept.Interceptor
import coil.request.ImageRequest
import coil.request.ImageResult
import coil.request.SuccessResult
import coil.size.Size
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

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

    private fun chain(answer: suspend (ImageRequest) -> ImageResult): Interceptor.Chain =
        object : Interceptor.Chain {
            override val request: ImageRequest = ImageRequest.Builder(context).data(cover).build()
            override val size: Size = Size.ORIGINAL

            override fun withRequest(request: ImageRequest): Interceptor.Chain = this

            override fun withSize(size: Size): Interceptor.Chain = this

            override suspend fun proceed(request: ImageRequest): ImageResult = answer(request)
        }
}
