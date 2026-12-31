package org.evoionosp.abstrak.bookdetails
import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Looper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import coil.Coil
import coil.ImageLoader
import coil.decode.DataSource
import coil.intercept.Interceptor
import coil.request.ImageResult
import coil.request.SuccessResult
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.evoionosp.abstrak.closeAfter
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookEntity
import org.evoionosp.abstrak.data.audiobook.local.entity.BookProgressEntity
import org.evoionosp.abstrak.data.audiobook.repository.AudiobookRepositoryImpl
import org.evoionosp.abstrak.data.audiobook.repository.ProgressRepositoryImpl
import org.evoionosp.abstrak.data.library.local.db.AbstrakDatabase
import org.evoionosp.abstrak.data.library.remote.api.AudiobookshelfLibraryApiService
import org.evoionosp.abstrak.data.library.remote.api.AudiobookshelfLibraryServiceFactory
import org.evoionosp.abstrak.data.library.remote.dto.AudioTrackDto
import org.evoionosp.abstrak.data.library.remote.dto.ChapterDto
import org.evoionosp.abstrak.data.library.remote.dto.LibraryItemDto
import org.evoionosp.abstrak.data.library.remote.dto.LibraryItemMediaDto
import org.evoionosp.abstrak.data.library.remote.dto.LibraryItemMetadataDto
import org.evoionosp.abstrak.data.library.remote.dto.MediaProgressDto
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.playback.PlaybackPositionCalculator
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveAudiobookDetailUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveAudiobookUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveBookProgressUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.RefreshAudiobookDetailUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.RefreshBookProgressUseCase
import org.evoionosp.abstrak.domain.auth.SessionRefreshCoordinator
import org.evoionosp.abstrak.domain.auth.model.LoginResult
import org.evoionosp.abstrak.domain.auth.repository.AuthRepository
import org.evoionosp.abstrak.domain.bookmark.usecase.ObserveBookmarksUseCase
import org.evoionosp.abstrak.domain.download.DownloadScopeCalculator
import org.evoionosp.abstrak.domain.download.usecase.ObserveBookDownloadsUseCase
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.usecase.GetCurrentSessionUseCase
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.testing.FakeAppSettingsStore
import org.evoionosp.abstrak.domain.testing.FakeBookmarkRepository
import org.evoionosp.abstrak.domain.testing.FakeConnectivityObserver
import org.evoionosp.abstrak.domain.testing.FakeDownloadRepository
import org.evoionosp.abstrak.domain.testing.FakeServerReachability
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.domain.time.WallClock
import org.evoionosp.abstrak.playback.PlaybackConnection
import org.evoionosp.abstrak.playback.PlaybackState
import org.evoionosp.abstrak.presentation.bookdetails.BookDetailsOpener
import org.evoionosp.abstrak.presentation.bookdetails.BookDetailsReadiness
import org.evoionosp.abstrak.presentation.bookdetails.BookDetailsRoute
import org.evoionosp.abstrak.presentation.bookdetails.BookDetailsSnapshot
import org.evoionosp.abstrak.presentation.bookdetails.BookDetailsUiState
import org.evoionosp.abstrak.presentation.bookdetails.BookDetailsViewModel
import org.evoionosp.abstrak.presentation.bookdetails.BookDownloads
import org.evoionosp.abstrak.presentation.bookdetails.DetailsState
import org.evoionosp.abstrak.presentation.bookdetails.Offline
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakTheme
import org.evoionosp.abstrak.presentation.designsystem.theme.ThemePreference
import org.evoionosp.abstrak.presentation.ui.book.BookPlaceEditor
import org.evoionosp.abstrak.presentation.ui.bookmark.BookmarkInteractions
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogAvailability
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogAvailabilitySource
import org.evoionosp.abstrak.presentation.ui.download.ChapterDownloads
import org.evoionosp.abstrak.presentation.ui.message.LocalSnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Book Details opened as a tap on a book's card opens it, over a real Room database: the app reads the device's copy
 * of the book first, so the page's first frame is the book itself, never a loading page or defaults for what the
 * device has. Each test starts as a new process does, with nothing of the book in memory.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BookDetailsFirstFrameTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val database = Room.inMemoryDatabaseBuilder(context, AbstrakDatabase::class.java).build()
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val sessions = FakeSessionStore(SESSION)
    private val api = mockk<AudiobookshelfLibraryApiService>()
    private val services = mockk<AudiobookshelfLibraryServiceFactory> { every { create(any()) } returns api }
    private val audiobooks =
        AudiobookRepositoryImpl(
            database = database,
            audiobookDao = database.audiobookDao(),
            audiobookDetailDao = database.audiobookDetailDao(),
            bookProgressDao = database.bookProgressDao(),
            syncStateDao = database.librarySyncStateDao(),
            serviceFactory = services,
            connectivityObserver = FakeConnectivityObserver(initiallyConnected = true),
            ioDispatcher = Dispatchers.IO,
            sessionOwnership = { true },
            clock = { NOW },
            serverReachability = FakeServerReachability(),
        )
    private val progress =
        ProgressRepositoryImpl(
            database = database,
            bookProgressDao = database.bookProgressDao(),
            pendingProgressDao = database.pendingProgressDao(),
            serviceFactory = services,
            connectivityObserver = FakeConnectivityObserver(initiallyConnected = true),
            ioDispatcher = Dispatchers.IO,
            sessionOwnership = { true },
            clock = { NOW },
            serverReachability = FakeServerReachability(),
        )
    private val validSession = GetValidSessionUseCase(sessions, SessionRefreshCoordinator(sessions, NoAuth))
    private val bookmarks = FakeBookmarkRepository()
    private val downloads = FakeDownloadRepository()

    /** The one copy the app keeps, as its singleton: read by a tap, taken by the page. */
    private val snapshot =
        BookDetailsSnapshot(
            ObserveAudiobookUseCase(audiobooks),
            ObserveAudiobookDetailUseCase(audiobooks),
            ObserveBookProgressUseCase(progress),
            ObserveBookmarksUseCase(bookmarks),
            ObserveBookDownloadsUseCase(downloads),
        )
    private val playback = mockk<PlaybackConnection>(relaxUnitFun = true)

    /** Whether the phone is online, as the app knows it. */
    private val availability = MutableStateFlow(CatalogAvailability())
    private var themeFromCover by mutableStateOf(true)
    private var detailRequests = 0
    private var progressRequests = 0
    private val pages = mutableListOf<BookDetailsViewModel>()

    @Before
    fun setUp() {
        every { playback.playbackState } returns MutableStateFlow(PlaybackState())
        Coil.setImageLoader(ImageLoader.Builder(context).components { add(CoversOnDevice) }.build())
    }

    @After
    fun tearDown() {
        Coil.reset()
        database.closeAfter(pages.map { it.viewModelScope } + background)
    }

    @Test
    fun `a book opened before draws in full on its page's first frame, after a cold start`() {
        val book = openedBefore(title = "The Cold Open")
        val frames = mutableListOf<BookDetailsUiState>()
        show(open(book), frames)
        // the first frame, before any other
        composeRule.onNodeWithContentDescription(LOADING).assertDoesNotExist()
        composeRule.onNodeWithText("The Cold Open").assertExists()
        composeRule.onNodeWithText("3 chapters").assertExists()
        composeRule.onNodeWithText(DESCRIPTION, substring = true, useUnmergedTree = true).assertExists()
        composeRule.onNode(hasText("Continue", substring = true)).assertExists()
        composeRule.onNode(hasText("Mark finished") or hasContentDescription("Mark finished")).assertExists()
        composeRule.onNode(hasText("Reset progress") or hasContentDescription("Reset progress")).assertExists()
        composeRule.onNodeWithContentDescription(DETAILS_LOADING).assertDoesNotExist()
        val first = frames.first()
        assertEquals(DetailsState.LOADED, first.details)
        assertEquals(1_234.0, first.progressSeconds, 0.0)
        assertEquals(1, first.currentChapterIndex)
        // in the cover's colors, worked out from the device's copy before the page opened: the app's own differ
        val firstColor = playButtonColor()
        themeFromCover = false
        composeRule.mainClock.advanceTimeBy(2_000)
        assertFalse("the first frame had the app's colors, $firstColor", firstColor.isCloseTo(playButtonColor()))
    }

    @Test
    fun `a book opened before draws in full on its page's first frame when it opens again`() {
        val book = openedBefore(title = "The Second Open")
        var page by mutableStateOf(open(book))
        val frames = mutableListOf<BookDetailsUiState>()
        show({ page }, frames)
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        // back to the card, and the same book again: a new page, as navigation makes it
        val again = open(book)
        frames.clear()
        composeRule.mainClock.autoAdvance = false
        page = again
        Snapshot.sendApplyNotifications()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithContentDescription(LOADING).assertDoesNotExist()
        composeRule.onNodeWithText("The Second Open").assertExists()
        composeRule.onNodeWithText("3 chapters").assertExists()
        assertEquals(DetailsState.LOADED, frames.first().details)
        assertEquals(1_234.0, frames.first().progressSeconds, 0.0)
    }

    @Test
    fun `a book never opened draws the catalog's copy on its first frame, with placeholders where its details land`() {
        runBlocking { database.audiobookDao().upsertAudiobooks(listOf(catalogEntity("A Stranger Book"))) }
        val details = CompletableDeferred<LibraryItemDto>()
        coEvery { api.item(any(), BOOK_ID, any()) } coAnswers {
            detailRequests++
            details.await()
        }
        coEvery { api.mediaProgress(any(), BOOK_ID) } coAnswers { awaitCancellation() }
        val frames = mutableListOf<BookDetailsUiState>()
        show(open(catalogBook("A Stranger Book")), frames)
        composeRule.onNodeWithContentDescription(LOADING).assertDoesNotExist()
        composeRule.onNodeWithText("A Stranger Book").assertExists()
        composeRule.onNodeWithText("10h").assertExists()
        composeRule.onNodeWithText("Play").assertExists()
        composeRule.onNodeWithContentDescription(DETAILS_LOADING).assertExists()
        assertEquals(DetailsState.LOADING, frames.first().details)
        val title = composeRule.onNodeWithText("A Stranger Book").getUnclippedBoundsInRoot()
        val play = composeRule.onNodeWithText("Play").getUnclippedBoundsInRoot()
        val chips = chipsRow()
        // the details come
        composeRule.mainClock.autoAdvance = true
        details.complete(itemDto("A Stranger Book"))
        composeRule.waitUntil(timeoutMillis = 10_000) {
            pump()
            frames.last().details == DetailsState.LOADED
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("3 chapters").assertExists()
        composeRule.onNodeWithContentDescription(DETAILS_LOADING).assertDoesNotExist()
        // where the placeholders were: nothing above the credits moved
        assertEquals(title, composeRule.onNodeWithText("A Stranger Book").getUnclippedBoundsInRoot())
        assertEquals(play, composeRule.onNodeWithText("Play").getUnclippedBoundsInRoot())
        assertEquals(chips, chipsRow())
        assertEquals(1, detailRequests)
    }

    @Test
    fun `an open page follows the catalog's new edition and refreshes its details`() {
        val book = openedBefore(title = "The Same Edition")
        val page = open(book)
        show(page, mutableListOf())
        composeRule.mainClock.autoAdvance = true
        pumpUntil { progressRequests == 2 }
        settle()
        assertEquals(1, detailRequests)

        val updatedAt = UPDATED_AT + 60_000L
        val answer = CompletableDeferred<LibraryItemDto>()
        coEvery { api.item(any(), BOOK_ID, any()) } coAnswers {
            detailRequests++
            answer.await()
        }
        runBlocking {
            database.audiobookDao().upsertAudiobooks(
                listOf(catalogEntity("The New Edition").copy(author = "New Author", updatedAtMillis = updatedAt)),
            )
        }
        pumpUntil {
            page.uiState.value.audiobook
                ?.title == "The New Edition" && detailRequests == 2
        }
        val refreshing = page.uiState.value
        assertEquals("New Author", refreshing.audiobook?.author)
        assertEquals(DetailsState.LOADED, refreshing.details)
        assertEquals(3, refreshing.chapters.size)

        val item = itemDto("The New Edition")
        answer.complete(item.copy(updatedAt = updatedAt, media = item.media?.copy(chapters = emptyList())))
        pumpUntil {
            page.uiState.value.chapters
                .isEmpty()
        }
        settle()
        assertEquals(2, detailRequests)
    }

    @Test
    fun `the server's record of the book's progress, the same as the device's, changes nothing on screen`() {
        val book = openedBefore(title = "The Same Place")
        val answered = CompletableDeferred<Unit>()
        coEvery { api.mediaProgress(any(), BOOK_ID) } coAnswers {
            answered.complete(Unit)
            PROGRESS
        }
        val frames = mutableListOf<BookDetailsUiState>()
        show(open(book), frames)
        val first = frames.first()
        composeRule.mainClock.autoAdvance = true
        pumpUntil { answered.isCompleted }
        settle()
        composeRule.waitForIdle()
        assertTrue("the screen changed: ${frames.distinct()}", frames.all { it == first })
        coVerify(exactly = 2) { api.mediaProgress(any(), BOOK_ID) }
    }

    @Test
    fun `offline, a book not downloaded opens on its place, with Play off and why under it, and its details come once online`() {
        // never opened, with the place another device left it at, which the catalog's refresh brought
        runBlocking {
            database.audiobookDao().upsertAudiobooks(listOf(catalogEntity("The Far Shore")))
            database.bookProgressDao().upsertAll(
                listOf(BookProgressEntity(BOOK_ID, 600.0, 36_000.0, 600.0 / 36_000.0, false, null, NOW - 60_000L)),
            )
        }
        coEvery { api.item(any(), BOOK_ID, any()) } coAnswers {
            detailRequests++
            itemDto("The Far Shore")
        }
        coEvery { api.mediaProgress(any(), BOOK_ID) } coAnswers {
            progressRequests++
            awaitCancellation()
        }
        availability.value = CatalogAvailability(isOnline = false)
        val frames = mutableListOf<BookDetailsUiState>()
        show(open(catalogBook("The Far Shore")), frames)
        // the first frame
        composeRule.onNodeWithText("The Far Shore").assertExists()
        composeRule.onNode(hasText("Continue", substring = true)).assertIsNotEnabled()
        composeRule.onNodeWithText("You're offline, and this book isn't downloaded.").assertExists()
        composeRule.onNodeWithText(DETAILS_OFFLINE).assertExists()
        composeRule.onNodeWithText("Retry").assertDoesNotExist()
        val first = frames.first()
        assertEquals(600.0, first.progressSeconds, 0.0)
        assertEquals(DetailsState.UNAVAILABLE, first.details)
        assertEquals(Offline.NO_CONNECTION, first.offline)
        settle()
        assertEquals(0, detailRequests + progressRequests)
        // back online: the details load by themselves, and Play plays
        composeRule.mainClock.autoAdvance = true
        availability.value = CatalogAvailability(isOnline = true)
        composeRule.waitUntil(timeoutMillis = 10_000) {
            pump()
            frames.last().details == DetailsState.LOADED
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("3 chapters").assertExists()
        composeRule.onNodeWithText(DETAILS_OFFLINE).assertDoesNotExist()
        composeRule.onNode(hasText("Continue", substring = true)).assertIsEnabled()
        assertEquals(1, detailRequests)
    }

    /**
     * A book opened on an earlier day, as the device keeps it: its details, chapters and tracks as the server sent
     * them, and its place, 1,234 s in, as the server's record had it.
     */
    private fun openedBefore(title: String): Audiobook {
        runBlocking { database.audiobookDao().upsertAudiobooks(listOf(catalogEntity(title))) }
        coEvery { api.item(any(), BOOK_ID, any()) } coAnswers {
            detailRequests++
            itemDto(title)
        }
        coEvery { api.mediaProgress(any(), BOOK_ID) } coAnswers {
            progressRequests++
            PROGRESS
        }
        runBlocking {
            audiobooks.refreshAudiobookDetail(SESSION.baseUrl, SESSION.accessToken, LIBRARY_ID, BOOK_ID)
            progress.fetchProgress(SESSION.baseUrl, SESSION.accessToken, BOOK_ID)
        }
        // the card's copy: the catalog's, with its place
        return runBlocking { audiobooks.observeAudiobook(LIBRARY_ID, BOOK_ID).first() }!!
    }

    /** Opens [book]'s page as a tap on its card does: the device's copy is read first, then the page is made. */
    private fun open(book: Audiobook): BookDetailsViewModel {
        val opener = BookDetailsOpener(BookDetailsReadiness(snapshot, FakeAppSettingsStore(), context, Dispatchers.Default))
        val opened = mutableListOf<Audiobook>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        scope.launch { opener.ready.collect { opened += it } }
        pump()
        opener.open(book, coverPx = COVER_PX)
        pumpUntil { opened.isNotEmpty() }
        scope.cancel()
        return bookDetails()
    }

    private fun show(
        viewModel: BookDetailsViewModel,
        frames: MutableList<BookDetailsUiState>,
    ) = show({ viewModel }, frames)

    /** Shows the page [viewModel] gives, recording what each composition draws, and stops at the first frame. */
    private fun show(
        viewModel: () -> BookDetailsViewModel,
        frames: MutableList<BookDetailsUiState>,
    ) {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            AbstrakTheme(themePreference = ThemePreference.LIGHT, animateColors = false) {
                CompositionLocalProvider(
                    LocalSnackbarController provides SnackbarController(),
                ) {
                    val page = viewModel()
                    key(page) {
                        val state = page.uiState.collectAsState().value
                        SideEffect { frames += state }
                        BookDetailsRoute(onBackClick = {}, onOpenPlayer = {}, themeFromCover = themeFromCover, viewModel = page)
                    }
                }
            }
        }
    }

    /** The page as navigation makes it, from the route's ids. */
    private fun bookDetails() =
        BookDetailsViewModel(
            savedStateHandle = SavedStateHandle(mapOf("libraryId" to LIBRARY_ID, "audiobookId" to BOOK_ID)),
            playbackConnection = playback,
            observeAudiobookDetail = ObserveAudiobookDetailUseCase(audiobooks),
            observeAudiobook = ObserveAudiobookUseCase(audiobooks),
            refreshAudiobookDetail = RefreshAudiobookDetailUseCase(audiobooks, validSession),
            refreshBookProgress = RefreshBookProgressUseCase(progress, validSession),
            observeBookProgress = ObserveBookProgressUseCase(progress),
            serverReachability = FakeServerReachability(),
            catalogAvailability =
                mockk<CatalogAvailabilitySource> {
                    every { availability } returns this@BookDetailsFirstFrameTest.availability
                },
            downloads =
                BookDownloads(
                    byChapter =
                        ChapterDownloads(ObserveBookDownloadsUseCase(downloads), mockk(), mockk(), mockk(), DownloadScopeCalculator()),
                    downloadBook = mockk(),
                    cancelBookDownload = mockk(),
                    deleteBookDownload = mockk(),
                    scopeCalculator = DownloadScopeCalculator(),
                    snackbar = SnackbarController(),
                    appScope = background,
                    mainDispatcher = Dispatchers.Main,
                ),
            placeEditor = BookPlaceEditor(playback, mockk(), GetCurrentSessionUseCase(sessions), background, Dispatchers.Main),
            appScope = background,
            bookmarkInteractions =
                BookmarkInteractions(
                    observe = ObserveBookmarksUseCase(bookmarks),
                    add = mockk(),
                    rename = mockk(),
                    delete = mockk(),
                    restore = mockk(),
                    refresh = mockk(relaxed = true),
                ),
            snackbar = SnackbarController(),
            clock = WallClock { NOW },
            snapshot = snapshot,
            positionCalculator = PlaybackPositionCalculator(),
        ).also { pages += it }

    /** The chips' row: the page's first row that scrolls sideways. */
    private fun chipsRow() =
        composeRule
            .onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange))[0]
            .getUnclippedBoundsInRoot()

    /** The play button's color, sampled inside its rounded start, clear of its icon. */
    private fun playButtonColor(): Color {
        val image = composeRule.onNode(hasText("Continue", substring = true)).captureToImage().toPixelMap()
        return image[(12 * composeRule.density.density).toInt(), image.height / 2]
    }

    private fun Color.isCloseTo(other: Color) =
        abs(red - other.red) < 0.02f && abs(green - other.green) < 0.02f && abs(blue - other.blue) < 0.02f

    /** Runs what the main thread has, while Room and the reads run on their own threads, until [done]. */
    private fun pumpUntil(done: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!done()) {
            check(System.nanoTime() < deadline) { "Timed out" }
            pump()
            Thread.sleep(1)
        }
    }

    private fun pump() = shadowOf(Looper.getMainLooper()).idle()

    /** Lets what the last step set off on other threads land: Room's writes and the reads they wake. */
    private fun settle() =
        repeat(50) {
            pump()
            Thread.sleep(2)
        }

    /** The book as the catalog's sync keeps it. */
    private fun catalogEntity(title: String) =
        AudiobookEntity(BOOK_ID, LIBRARY_ID, title, "Ann Author", COVER_URL, null, 36_000L, updatedAtMillis = UPDATED_AT)

    private fun catalogBook(title: String) = Audiobook(BOOK_ID, LIBRARY_ID, title, "Ann Author", COVER_URL, null, 36_000L)

    /** The book as `GET /api/items/{id}?expanded=1` sends it: three chapters, two audio files. */
    private fun itemDto(title: String) =
        LibraryItemDto(
            id = BOOK_ID,
            libraryId = LIBRARY_ID,
            mediaType = "book",
            updatedAt = UPDATED_AT,
            media =
                LibraryItemMediaDto(
                    durationInSeconds = 36_000f,
                    numTracks = 2,
                    chapters =
                        listOf(
                            ChapterDto("Arrival", 0f, 1_000f),
                            ChapterDto("The Long Road", 1_000f, 20_000f),
                            ChapterDto("Home Again", 20_000f, 36_000f),
                        ),
                    tracks =
                        listOf(
                            AudioTrackDto(0, 0f, 18_000f, "Part 1", "/api/items/$BOOK_ID/file/1", "audio/mpeg"),
                            AudioTrackDto(1, 18_000f, 18_000f, "Part 2", "/api/items/$BOOK_ID/file/2", "audio/mpeg"),
                        ),
                    metadata =
                        LibraryItemMetadataDto(
                            title = title,
                            authorName = "Ann Author",
                            description = DESCRIPTION,
                            genres = listOf("Adventure"),
                            publishedYear = "1999",
                        ),
                    size = 512_000_000L,
                ),
        )

    /** The device's copy of every cover, as Coil's disk cache gives it: the network is never needed. */
    private object CoversOnDevice : Interceptor {
        override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
            val cover = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(COVER_COLOR) }
            return SuccessResult(BitmapDrawable(chain.request.context.resources, cover), chain.request, DataSource.DISK)
        }
    }

    private object NoAuth : AuthRepository {
        override suspend fun login(
            baseUrl: String,
            username: String,
            password: String,
        ): LoginResult = error("not asked")

        override suspend fun refreshSession(
            baseUrl: String,
            refreshToken: String,
        ): LoginResult = error("not asked")
    }

    private companion object {
        const val LIBRARY_ID = "lib-1"
        const val BOOK_ID = "book-1"
        const val COVER_PX = 838
        const val COVER_URL = "https://example.com/api/items/book-1/cover?width=400&format=webp"

        /** A deep orange: the cover's colors are nothing like the app's. */
        const val COVER_COLOR = 0xFFE65100.toInt()
        const val LOADING = "Loading…"
        const val DETAILS_LOADING = "Loading this book's details"
        const val DETAILS_OFFLINE = "You're offline. This book's description and chapters will load once you're back online."
        const val DESCRIPTION = "A story told on the long road home."
        val NOW = System.currentTimeMillis()

        /** When the server last changed the book, as its library's sync and its details have it. */
        val UPDATED_AT = NOW - 86_400_000L
        val SESSION =
            LoginSession(
                accessToken = "token",
                refreshToken = "refresh-token",
                userId = "user-1",
                username = "demo",
                baseUrl = "https://example.com",
                signInId = "sign-in-1",
            )

        /** The server's record of the book: 1,234 s in, from an hour ago. */
        val PROGRESS =
            MediaProgressDto(
                libraryItemId = BOOK_ID,
                currentTime = 1_234.0,
                duration = 36_000.0,
                progress = 1_234.0 / 36_000.0,
                isFinished = false,
                lastUpdate = NOW - 3_600_000L,
            )
    }
}
