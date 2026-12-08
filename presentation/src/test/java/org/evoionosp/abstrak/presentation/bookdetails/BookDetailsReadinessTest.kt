package org.evoionosp.abstrak.presentation.bookdetails
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import coil.Coil
import coil.ImageLoader
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveAudiobookDetailUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveAudiobookUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveBookProgressUseCase
import org.evoionosp.abstrak.domain.bookmark.usecase.ObserveBookmarksUseCase
import org.evoionosp.abstrak.domain.download.usecase.ObserveBookDownloadsUseCase
import org.evoionosp.abstrak.domain.settings.AppSettings
import org.evoionosp.abstrak.domain.testing.FakeAppSettingsStore
import org.evoionosp.abstrak.domain.testing.FakeAudiobookRepository
import org.evoionosp.abstrak.domain.testing.FakeBookmarkRepository
import org.evoionosp.abstrak.domain.testing.FakeDownloadRepository
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakTheme
import org.evoionosp.abstrak.presentation.designsystem.theme.ThemePreference
import org.evoionosp.abstrak.presentation.ui.cover.CoverScheme
import org.evoionosp.abstrak.presentation.ui.cover.rememberCoverScheme
import org.evoionosp.abstrak.presentation.ui.image.CoverArt
import org.evoionosp.abstrak.presentation.ui.image.LocalAccessToken
import org.evoionosp.abstrak.presentation.ui.image.newCoverArtInterceptor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BookDetailsReadinessTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val catalog = FakeAudiobookRepository()
    private val settings = FakeAppSettingsStore()
    private val snapshot =
        BookDetailsSnapshot(
            ObserveAudiobookUseCase(catalog),
            ObserveAudiobookDetailUseCase(catalog),
            ObserveBookProgressUseCase(catalog),
            ObserveBookmarksUseCase(FakeBookmarkRepository()),
            ObserveBookDownloadsUseCase(FakeDownloadRepository()),
        )

    /** Covers drawn the app's way: a book without one gets a generated cover, whose colors the page takes. */
    @Before
    fun setUpImages() {
        Coil.setImageLoader(ImageLoader.Builder(composeRule.activity).components { add(newCoverArtInterceptor()) }.build())
    }

    @After
    fun tearDownImages() {
        Coil.reset()
    }

    /** Readies [book]'s page as the app does before it opens it, running the main thread meanwhile. */
    private fun prepare(book: Audiobook) {
        val readiness = BookDetailsReadiness(snapshot, settings, composeRule.activity.applicationContext, Dispatchers.Default)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val job = scope.launch { readiness.prepare(book, coverPx = 600) }
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!job.isCompleted) {
            check(System.nanoTime() < deadline) { "Timed out" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(1)
        }
        scope.cancel()
    }

    /** The cover's scheme as the page's first composition has it. */
    private fun firstScheme(book: Audiobook): CoverScheme {
        val frames = mutableListOf<CoverScheme>()
        composeRule.setContent {
            AbstrakTheme(themePreference = ThemePreference.LIGHT, animateColors = false) {
                CompositionLocalProvider(LocalAccessToken provides "") {
                    val scheme = rememberCoverScheme(CoverArt(book.coverUrl, book.title, book.author))
                    SideEffect { frames += scheme }
                }
            }
        }
        composeRule.waitForIdle()
        return frames.first()
    }

    @Test
    fun `a book's page is read from the device, and its first frame has the cover's colors`() {
        val book = Audiobook("book-1", "lib-1", "Readied Ahead", "A. Writer", "", null, 300L)
        prepare(book)
        assertTrue(snapshot.take("lib-1", "book-1")!!.isRead)
        val first = firstScheme(book)
        assertTrue("got $first", first is CoverScheme.Ready && first.scheme != null)
    }

    @Test
    fun `a cover no one worked out ahead settles in place after the first frame`() {
        val book = Audiobook("book-2", "lib-1", "Not Readied", "B. Writer", "", null, 300L)
        assertEquals(CoverScheme.Pending, firstScheme(book))
    }

    @Test
    fun `with the app's own colors, the cover's aren't worked out ahead`() {
        settings.state.value = AppSettings(useCoverTheme = false)
        val book = Audiobook("book-3", "lib-1", "Own Colors", "C. Writer", "", null, 300L)
        prepare(book)
        assertTrue(snapshot.take("lib-1", "book-3")!!.isRead)
        assertEquals(CoverScheme.Pending, firstScheme(book))
    }
}
