package org.evoionosp.abstrak.presentation.ui.nowplaying
import android.content.Context
import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import coil.Coil
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import io.mockk.every
import io.mockk.mockk
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.testing.FakeAppSettingsStore
import org.evoionosp.abstrak.playback.PlaybackConnection
import org.evoionosp.abstrak.playback.PlaybackState
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakTheme
import org.evoionosp.abstrak.presentation.designsystem.theme.ColorPalette
import org.evoionosp.abstrak.presentation.designsystem.theme.ContrastLevel
import org.evoionosp.abstrak.presentation.designsystem.theme.ThemePreference
import org.evoionosp.abstrak.presentation.player.theme.rememberPlayerColorScheme
import org.evoionosp.abstrak.presentation.ui.image.LocalAccessToken
import org.evoionosp.abstrak.presentation.ui.image.newCoverArtInterceptor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The mini player's first frame, readied from the device alone: Now Playing's word, the cover and its colors. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class NowPlayingReadinessTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val player = MutableStateFlow(PlaybackState())
    private val settings = FakeAppSettingsStore()

    /** What reached the image loader's HTTP client: only asks for a cached copy, which it answers with none. */
    private val requests = mutableListOf<Request>()
    private val diskCache by lazy { DiskCache.Builder().directory(context.cacheDir.resolve("readiness-images")).build() }

    @Before
    fun setUp() {
        val noNetwork =
            OkHttpClient
                .Builder()
                .addInterceptor { chain ->
                    synchronized(requests) { requests += chain.request() }
                    Response
                        .Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(504)
                        .message("Unsatisfiable Request (only-if-cached)")
                        .body("".toResponseBody())
                        .build()
                }.build()
        Coil.setImageLoader(
            ImageLoader
                .Builder(context)
                .components { add(newCoverArtInterceptor()) }
                .diskCache(diskCache)
                .callFactory(noNetwork)
                .build(),
        )
    }

    @After
    fun tearDown() {
        diskCache.clear()
        Coil.reset()
    }

    @Test
    fun `with no book in the player it's ready at once`() =
        runTest {
            readiness().awaitFirstFrame()
        }

    @Test
    fun `it waits for Now Playing's word on the book in the player, not on another`() =
        runTest {
            settings.setCoverTheme(false)
            player.value = PlaybackState(audiobook = book("waits", coverUrl = ""), isRestored = true)
            val readiness = readiness()
            val ready = async { readiness.awaitFirstFrame() }
            runCurrent()
            readiness.onStateLoaded("another")
            runCurrent()
            assertFalse(ready.isCompleted)
            readiness.onStateLoaded("waits")
            ready.await()
        }

    @Test
    fun `the player's first frame draws the cover and its colors from the device's copy, asking no server`() {
        val book = book("cached")
        cacheCover(book.coverUrl, Color(0xFF8E1B1B))
        player.value = PlaybackState(audiobook = book, isRestored = true)
        val readiness = readiness()
        readiness.onStateLoaded(book.id)
        awaitReady(readiness)
        val loader = Coil.imageLoader(context)
        assertNotNull(loader.memoryCache?.get(MemoryCache.Key(book.coverUrl)))
        assertTrue(synchronized(requests) { requests.all { it.cacheControl.onlyIfCached } })
        val frames = showPlayerColors(book)
        val app = ColorPalette.DEFAULT.colorScheme(isDark = true, contrastLevel = ContrastLevel.STANDARD)
        assertNotEquals(app.surface, frames.first().surface)
        assertNotEquals(app.primary, frames.first().primary)
        assertEquals(frames.last(), frames.first())
    }

    @Test
    fun `a book without a cover takes the colors of the one the app draws for it`() {
        val book = book("drawn", coverUrl = "")
        player.value = PlaybackState(audiobook = book, isRestored = true)
        val readiness = readiness()
        readiness.onStateLoaded(book.id)
        awaitReady(readiness)
        val frames = showPlayerColors(book)
        val app = ColorPalette.DEFAULT.colorScheme(isDark = true, contrastLevel = ContrastLevel.STANDARD)
        assertNotEquals(app.surface, frames.first().surface)
        assertEquals(frames.last(), frames.first())
    }

    @Test
    fun `with no copy on the device nothing waits on the network, and the player starts from the app's colors`() {
        val book = book("uncached")
        player.value = PlaybackState(audiobook = book, isRestored = true)
        val readiness = readiness()
        readiness.onStateLoaded(book.id)
        awaitReady(readiness)
        assertNull(Coil.imageLoader(context).memoryCache?.get(MemoryCache.Key(book.coverUrl)))
        assertTrue(synchronized(requests) { requests.isNotEmpty() && requests.all { it.cacheControl.onlyIfCached } })
        val app = ColorPalette.DEFAULT.colorScheme(isDark = true, contrastLevel = ContrastLevel.STANDARD)
        assertEquals(app.surface, showPlayerColors(book).first().surface)
    }

    /** Coil hands part of each request to the main thread, which this test runs, so it's kept turning meanwhile. */
    private fun awaitReady(readiness: NowPlayingReadiness) {
        val ready = CoroutineScope(Dispatchers.Default).async { readiness.awaitFirstFrame() }
        repeat(1_000) {
            if (ready.isCompleted) return runBlocking { ready.await() }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        error("Not ready")
    }

    private fun readiness(): NowPlayingReadiness {
        val connection = mockk<PlaybackConnection>()
        every { connection.playbackState } returns player
        return NowPlayingReadiness(connection, settings, context, Dispatchers.Default)
    }

    /** The player's colors on each frame, dark, from its first, as the player themes itself with them. */
    private fun showPlayerColors(book: Audiobook): List<ColorScheme> {
        val frames = mutableListOf<ColorScheme>()
        composeRule.setContent {
            AbstrakTheme(themePreference = ThemePreference.DARK, animateColors = false) {
                CompositionLocalProvider(LocalAccessToken provides "") {
                    val scheme = rememberPlayerColorScheme(book, themeFromCover = true)
                    SideEffect { frames += scheme }
                }
            }
        }
        composeRule.waitForIdle()
        return frames
    }

    /** The cover at [url] as the image cache keeps it once shown: a plain [color] image. */
    private fun cacheCover(
        url: String,
        color: Color,
    ) {
        val image = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(color.toArgb()) }
        val bytes = ByteArrayOutputStream().also { image.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val editor = requireNotNull(diskCache.openEditor(url))
        diskCache.fileSystem.write(editor.data) { write(bytes) }
        editor.commit()
    }

    private fun book(
        id: String,
        coverUrl: String = "https://example.com/api/items/$id/cover",
    ) = Audiobook(id, "lib-1", "Book $id", "An Author", coverUrl, null, 300)
}
