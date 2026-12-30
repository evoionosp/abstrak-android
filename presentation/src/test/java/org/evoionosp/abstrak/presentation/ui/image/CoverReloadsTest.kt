package org.evoionosp.abstrak.presentation.ui.image
import android.content.Context
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toDrawable
import coil.Coil
import coil.ImageLoader
import coil.decode.DataSource
import coil.intercept.Interceptor
import coil.request.ImageResult
import coil.request.SuccessResult
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import org.evoionosp.abstrak.presentation.ui.book.BookCover
import org.evoionosp.abstrak.presentation.ui.book.BookCoverBackdrop
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Covers on screen that couldn't load for want of the server load again when asked, with no scroll; the rest stay. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CoverReloadsTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val reloads = CoverReloads()

    /** Every address the server was asked for, in order. */
    private val asked = CopyOnWriteArrayList<String>()

    @Volatile
    private var serverAnswers = false

    @Before
    fun setUp() {
        val context = composeRule.activity
        Coil.setImageLoader(
            ImageLoader
                .Builder(context)
                .components {
                    add(newCoverArtInterceptor(reloads))
                    add(Server(context))
                }.build(),
        )
    }

    @After
    fun tearDown() {
        Coil.reset()
    }

    @Test
    fun `a cover and its backdrop that couldn't load load again once asked, and a cover that loaded doesn't`() {
        composeRule.setContent {
            CompositionLocalProvider(LocalAccessToken provides "", LocalCoverReloads provides reloads) {
                Column {
                    BookCover(coverUrl = FAILED, title = "Dune", author = "Frank Herbert", modifier = Modifier.size(40.dp))
                    BookCoverBackdrop(coverUrl = FAILED, title = "Dune", author = "Frank Herbert", modifier = Modifier.size(40.dp))
                    BookCover(coverUrl = LOADED, title = "Emma", author = "Jane Austen", modifier = Modifier.size(40.dp))
                }
            }
        }
        awaitAsked { asked.count { it == FAILED } == 2 && LOADED in asked }
        serverAnswers = true
        composeRule.runOnIdle { reloads.reloadFailed() }
        composeRule.waitForIdle()
        awaitAsked { asked.count { it == FAILED } == 4 }
        composeRule.waitForIdle()
        assertEquals(1, asked.count { it == LOADED })
        // loaded now: the next round leaves it be
        composeRule.runOnIdle { reloads.reloadFailed() }
        composeRule.waitForIdle()
        assertEquals(4, asked.count { it == FAILED })
    }

    @Test
    fun `a cover only the server turned down isn't asked for again`() {
        reloads.onFailed(FAILED)
        reloads.onLoaded(FAILED)
        reloads.reloadFailed()
        assertEquals(0, reloads.round(FAILED))
        reloads.onFailed(FAILED)
        reloads.reloadFailed()
        assertEquals(1, reloads.round(FAILED))
    }

    private fun awaitAsked(condition: () -> Boolean) {
        try {
            composeRule.waitUntil(timeoutMillis = 10_000, condition = condition)
        } catch (e: Throwable) {
            throw AssertionError("asked for $asked", e)
        }
    }

    /** The server: [FAILED] doesn't answer until [serverAnswers]; anything else does. */
    private inner class Server(
        private val context: Context,
    ) : Interceptor {
        override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
            val url = chain.request.data as String
            asked += url
            if (url == FAILED && !serverAnswers) throw IOException("timeout")
            val drawable = createBitmap(4, 4).apply { eraseColor(Color.RED) }.toDrawable(context.resources)
            return SuccessResult(drawable, chain.request, DataSource.NETWORK)
        }
    }

    private companion object {
        const val FAILED = "https://example.com/api/items/book-1/cover"
        const val LOADED = "https://example.com/api/items/book-2/cover"
    }
}
