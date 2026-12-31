package org.evoionosp.abstrak.startup
import android.app.Application
import android.content.Context
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.mockk.Called
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.evoionosp.abstrak.closeAfter
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookChapterEntity
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookDetailEntity
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookEntity
import org.evoionosp.abstrak.data.audiobook.local.entity.BookProgressEntity
import org.evoionosp.abstrak.data.audiobook.repository.AudiobookRepositoryImpl
import org.evoionosp.abstrak.data.audiobook.repository.ProgressRepositoryImpl
import org.evoionosp.abstrak.data.library.local.db.AbstrakDatabase
import org.evoionosp.abstrak.data.library.local.entity.LibraryEntity
import org.evoionosp.abstrak.data.library.local.entity.LibrarySyncStateEntity
import org.evoionosp.abstrak.data.library.remote.api.AudiobookshelfLibraryServiceFactory
import org.evoionosp.abstrak.data.library.repository.LibraryRepositoryImpl
import org.evoionosp.abstrak.data.session.LastBookDataStore
import org.evoionosp.abstrak.data.stats.local.ListeningStatsStore
import org.evoionosp.abstrak.data.stats.local.StoredListening
import org.evoionosp.abstrak.data.stats.remote.mapper.ListeningDevice
import org.evoionosp.abstrak.data.stats.repository.ListeningStatsRepositoryImpl
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookDetail
import org.evoionosp.abstrak.domain.audiobook.model.LastBook
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.playback.PlaybackPositionCalculator
import org.evoionosp.abstrak.domain.audiobook.playback.ProgressReadOrder
import org.evoionosp.abstrak.domain.audiobook.repository.AudiobookRepository
import org.evoionosp.abstrak.domain.audiobook.repository.LastBookStore
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveAudiobookDetailUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveBookProgressUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.RefreshAudiobookDetailUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.RestoreLastBookUseCase
import org.evoionosp.abstrak.domain.auth.SessionRefreshCoordinator
import org.evoionosp.abstrak.domain.auth.model.LoginData
import org.evoionosp.abstrak.domain.auth.model.LoginResult
import org.evoionosp.abstrak.domain.auth.repository.AuthRepository
import org.evoionosp.abstrak.domain.bookmark.sync.PendingBookmarksFlusher
import org.evoionosp.abstrak.domain.bookmark.usecase.ObserveBookmarksUseCase
import org.evoionosp.abstrak.domain.catalog.CatalogRefreshTracker
import org.evoionosp.abstrak.domain.catalog.ShelfPicks
import org.evoionosp.abstrak.domain.catalog.model.LibrarySort
import org.evoionosp.abstrak.domain.catalog.model.LibraryView
import org.evoionosp.abstrak.domain.catalog.usecase.ObserveHomeShelvesUseCase
import org.evoionosp.abstrak.domain.catalog.usecase.RefreshHomeCatalogUseCase
import org.evoionosp.abstrak.domain.download.DownloadScopeCalculator
import org.evoionosp.abstrak.domain.download.usecase.ObserveBookDownloadsUseCase
import org.evoionosp.abstrak.domain.download.usecase.ObserveDownloadedBooksUseCase
import org.evoionosp.abstrak.domain.library.model.AudiobookLibrary
import org.evoionosp.abstrak.domain.library.repository.LibraryRepository
import org.evoionosp.abstrak.domain.library.usecase.SelectLibraryUseCase
import org.evoionosp.abstrak.domain.library.usecase.SyncLibraryBooksUseCase
import org.evoionosp.abstrak.domain.server.ServerReachability
import org.evoionosp.abstrak.domain.session.AccountDataLock
import org.evoionosp.abstrak.domain.session.CoverArtCache
import org.evoionosp.abstrak.domain.session.DownloadStore
import org.evoionosp.abstrak.domain.session.LocalCatalogCleaner
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.PlayerLogoutHandler
import org.evoionosp.abstrak.domain.session.SessionChangeLock
import org.evoionosp.abstrak.domain.session.usecase.ClearAccountDataUseCase
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.session.usecase.LogoutUserUseCase
import org.evoionosp.abstrak.domain.session.usecase.ObserveSessionUseCase
import org.evoionosp.abstrak.domain.session.usecase.SaveSessionResult
import org.evoionosp.abstrak.domain.settings.AppSettings
import org.evoionosp.abstrak.domain.settings.AppSettingsStore
import org.evoionosp.abstrak.domain.stats.sync.PendingListeningFlusher
import org.evoionosp.abstrak.domain.testing.EnglishNames
import org.evoionosp.abstrak.domain.testing.FakeAppSettingsStore
import org.evoionosp.abstrak.domain.testing.FakeBookmarkRepository
import org.evoionosp.abstrak.domain.testing.FakeConnectivityObserver
import org.evoionosp.abstrak.domain.testing.FakeDownloadRepository
import org.evoionosp.abstrak.domain.testing.FakeLastBookStore
import org.evoionosp.abstrak.domain.testing.FakeLocalNetworkAccess
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.domain.testing.testSaveSessionUseCase
import org.evoionosp.abstrak.domain.time.WallClock
import org.evoionosp.abstrak.playback.ChapterNavigator
import org.evoionosp.abstrak.playback.LastBookRestore
import org.evoionosp.abstrak.playback.MediaControllerConnector
import org.evoionosp.abstrak.playback.PlaybackConnection
import org.evoionosp.abstrak.playback.PlaybackState
import org.evoionosp.abstrak.playback.StreamHealth
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakTheme
import org.evoionosp.abstrak.presentation.designsystem.theme.ThemePreference
import org.evoionosp.abstrak.presentation.home.HomeRoute
import org.evoionosp.abstrak.presentation.home.HomeUiState
import org.evoionosp.abstrak.presentation.home.HomeViewModel
import org.evoionosp.abstrak.presentation.library.LibraryRoute
import org.evoionosp.abstrak.presentation.library.LibraryUiState
import org.evoionosp.abstrak.presentation.library.LibraryViewModel
import org.evoionosp.abstrak.presentation.player.NowPlayingViewModel
import org.evoionosp.abstrak.presentation.splash.SplashViewModel
import org.evoionosp.abstrak.presentation.splash.StartupState
import org.evoionosp.abstrak.presentation.ui.bookmark.BookmarkInteractions
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogAvailability
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogAvailabilitySource
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogRefresher
import org.evoionosp.abstrak.presentation.ui.catalog.HomeShelvesSnapshot
import org.evoionosp.abstrak.presentation.ui.catalog.LocalCatalogAvailability
import org.evoionosp.abstrak.presentation.ui.download.ChapterDownloads
import org.evoionosp.abstrak.presentation.ui.download.DownloadedBooksSnapshot
import org.evoionosp.abstrak.presentation.ui.localnetwork.LocalNetworkPrompt
import org.evoionosp.abstrak.presentation.ui.message.LocalSnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.evoionosp.abstrak.presentation.ui.nowplaying.NowPlayingReadiness
import org.evoionosp.abstrak.presentation.ui.settings.AppSettingsSnapshot
import org.evoionosp.abstrak.presentation.ui.state.ScreenState
import org.evoionosp.abstrak.presentation.ui.stats.ListeningSnapshot
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * From a start with the app signed in to Home's and the Library tab's first frame, over a real Room database with a
 * 1,500-book library: the splash reads only the device, and the first frame after it is the cached library, with the
 * last book in the mini player.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FirstFrameTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val database = Room.inMemoryDatabaseBuilder(context, AbstrakDatabase::class.java).build()
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val connectivity = FakeConnectivityObserver(initiallyConnected = true)
    private val tracker = CatalogRefreshTracker()
    private val settings = FakeAppSettingsStore()

    // an expired token, and a server that would take 45 seconds to refresh it
    private val sessions = FakeSessionStore(SESSION.copy(accessTokenExpiresAtEpochSeconds = 1L))
    private val auth = SlowAuthRepository()
    private val services = mockk<AudiobookshelfLibraryServiceFactory>()
    private val libraries =
        LibraryRepositoryImpl(
            database = database,
            libraryDao = database.libraryDao(),
            audiobookDao = database.audiobookDao(),
            syncStateDao = database.librarySyncStateDao(),
            serviceFactory = services,
            connectivityObserver = connectivity,
            ioDispatcher = Dispatchers.IO,
            sessionOwnership = { true },
            serverReachability = ServerReachability { false },
        )
    private val audiobooks =
        AudiobookRepositoryImpl(
            database = database,
            audiobookDao = database.audiobookDao(),
            audiobookDetailDao = database.audiobookDetailDao(),
            bookProgressDao = database.bookProgressDao(),
            syncStateDao = database.librarySyncStateDao(),
            serviceFactory = services,
            connectivityObserver = connectivity,
            ioDispatcher = Dispatchers.IO,
            sessionOwnership = { true },
            clock = { NOW },
            serverReachability = ServerReachability { false },
        )
    private val progress =
        ProgressRepositoryImpl(
            database = database,
            bookProgressDao = database.bookProgressDao(),
            pendingProgressDao = database.pendingProgressDao(),
            serviceFactory = services,
            connectivityObserver = connectivity,
            ioDispatcher = Dispatchers.IO,
            sessionOwnership = { true },
            clock = { NOW },
            serverReachability = ServerReachability { false },
        )

    // the listening stats as the device keeps them, in their own file
    private val listeningStats = ListeningStatsStore(context)
    private val listening by lazy {
        ListeningSnapshot(
            ListeningStatsRepositoryImpl(
                store = listeningStats,
                bookProgressDao = database.bookProgressDao(),
                sessionDao = database.listeningSessionDao(),
                audiobookDao = database.audiobookDao(),
                device = ListeningDevice(context),
                serviceFactory = services,
                connectivityObserver = connectivity,
                sessionOwnership = { true },
                accountDataLock = AccountDataLock(),
                clock = { NOW },
                ioDispatcher = Dispatchers.IO,
            ),
            background,
        )
    }

    // the device's own last book store, in the session's file
    private val lastBooks = LastBookDataStore(context.getSharedPreferences("session_store", Context.MODE_PRIVATE), Dispatchers.IO)
    private val playbackScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val refreshDetail = mockk<RefreshAudiobookDetailUseCase>()
    private val viewModels = mutableListOf<ViewModel>()

    @After
    fun tearDown() {
        runBlocking { listeningStats.clear() }
        database.closeAfter(viewModels.map { it.viewModelScope } + playbackScope + background)
    }

    @Test
    fun `Home's first frame after the splash is the cached library, with no placeholder or empty copy`() {
        seedLibrary(synced = true)
        val snapshot = snapshot()
        val splash = splash(snapshot)
        val startedAt = System.nanoTime()
        pumpUntil { splash.uiState.value.startup == StartupState.Ready }
        val coldMillis = elapsedMillis(startedAt)
        assertTrue("The splash took $coldMillis ms", coldMillis < BUDGET_MILLIS)
        assertEquals(0, auth.refreshCalls)
        // an activity re-created while the app runs finds the shelves in memory
        val warmStart = System.nanoTime()
        val again = splash(snapshot)
        pumpUntil { again.uiState.value.startup == StartupState.Ready }
        println("Splash to Home with 1,500 books: first database access $coldMillis ms, warm ${elapsedMillis(warmStart)} ms")

        val firstFrames = mutableListOf<HomeUiState>()
        val home = homeViewModel(snapshot)
        show(firstFrames, home.uiState) { HomeRouteFor(home) }
        val shelves = (firstFrames.first().content as ScreenState.Content).value
        // on each shelf: Continue Listening and Recently Added, which Discover's pick of books not started leaves it off
        composeRule.onAllNodesWithText("Book 0001").assertCountEquals(2)
        assertEquals(ShelfPicks.SHELF_SIZE, shelves.discover.size)
        assertTrue(composeRule.onAllNodesWithText(shelves.discover.first().title!!).fetchSemanticsNodes().isNotEmpty())
        listOf(
            "No audiobook libraries found.",
            "Nothing in progress yet",
            "No titles to show yet",
            "Loading your library",
        ).forEach { composeRule.onNodeWithText(it, substring = true).assertDoesNotExist() }
        composeRule.onNodeWithContentDescription("Loading your library").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Profile").assert(hasStateDescription("Library sync: Synced 2 hours ago"))
        composeRule.onNodeWithText("Your Stats").assertDoesNotExist()
    }

    @Test
    fun `Home's first frame has the listening stats card, once the server's answer is on the device`() {
        seedLibrary(synced = true)
        val today = LocalDate.now()
        runBlocking {
            listeningStats.put(StoredListening(2, 33_600L, mapOf(today to 30_000L, today.minusDays(3) to 3_600L), NOW))
        }
        val snapshot = snapshot()
        val splash = splash(snapshot)
        pumpUntil { splash.uiState.value.startup == StartupState.Ready }
        val firstFrames = mutableListOf<HomeUiState>()
        val home = homeViewModel(snapshot)
        show(firstFrames, home.uiState) { HomeRouteFor(home) }
        assertEquals(33_600L, firstFrames.first().listening?.totalSeconds)
        composeRule.onNodeWithText("Your Stats").assertExists()
        composeRule.onNodeWithText("560 min").assertExists()
    }

    @Test
    fun `the Library tab's first frame is the cached library too`() {
        seedLibrary(synced = true)
        val snapshot = snapshot()
        val splash = splash(snapshot)
        pumpUntil { splash.uiState.value.startup == StartupState.Ready }
        val firstFrames = mutableListOf<LibraryUiState>()
        val library = libraryViewModel(snapshot)
        show(firstFrames, library.uiState) {
            LibraryRoute(onOpenProfile = {}, onSessionExpired = {}, onOpenAudiobook = {}, bottomBarPadding = 0.dp, viewModel = library)
        }
        assertTrue(firstFrames.first().content is ScreenState.Content)
        composeRule.onNodeWithText("Book 0001").assertExists()
        composeRule.onNodeWithText("No audiobooks yet.").assertDoesNotExist()
        composeRule.onNodeWithText("Not synced yet").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Profile").assert(hasStateDescription("Library sync: Synced 2 hours ago"))
    }

    @Test
    fun `the Library tab's first frame shows the books as the user last had them`() {
        seedLibrary(synced = true)
        runBlocking {
            val view = LibraryView(asList = true, finishedHiddenIn = "lib-1", sort = LibrarySort(isDescending = true))
            settings.updateLibraryView { view }
            database.bookProgressDao().upsertAll(listOf(BookProgressEntity("book-1500", 36_000.0, 36_000.0, 1.0, true, NOW, NOW)))
        }
        val inMemory = AppSettingsSnapshot(settings, background)
        pumpUntil { inMemory.settings.value != null }
        val snapshot = snapshot()
        val splash = splash(snapshot)
        pumpUntil { splash.uiState.value.startup == StartupState.Ready }
        val firstFrames = mutableListOf<LibraryUiState>()
        val library = libraryViewModel(snapshot, settingsStore = SettingsReadLater, settingsSnapshot = inMemory)
        show(firstFrames, library.uiState) {
            LibraryRoute(onOpenProfile = {}, onSessionExpired = {}, onOpenAudiobook = {}, bottomBarPadding = 0.dp, viewModel = library)
        }
        val first = firstFrames.first()
        assertTrue(first.libraryView.asList)
        assertTrue(first.isHidingFinished)
        val shelves = (first.content as ScreenState.Content).value
        assertEquals(
            listOf("Book 1499", "Book 1498"),
            shelves.audiobooks
                .single()
                .books
                .take(2)
                .map { it.title },
        )
        assertEquals(1_500, shelves.bookCount)
        composeRule.onNodeWithText("Book 1500").assertDoesNotExist()
        // only a row has the length
        composeRule.onAllNodesWithText("10:00:00").onFirst().assertExists()
    }

    @Test
    fun `a selected library that never synced opens Home loading, while its first sync runs in the background`() {
        seedLibrary(synced = false)
        val snapshot = snapshot()
        val splash = splash(snapshot)
        pumpUntil { splash.uiState.value.startup == StartupState.Ready }
        val firstFrames = mutableListOf<HomeUiState>()
        val home = homeViewModel(snapshot)
        show(firstFrames, home.uiState) { HomeRouteFor(home) }
        assertEquals(ScreenState.Loading, firstFrames.first().content)
        composeRule.onNodeWithContentDescription("Loading your library").assertExists()
        composeRule.onNodeWithText("No titles to show yet").assertDoesNotExist()
        composeRule.onNodeWithText("Nothing in progress yet").assertDoesNotExist()
    }

    @Test
    fun `offline, a selected library that never synced says so on Home, with a way to another library`() {
        seedLibrary(synced = false)
        connectivity.setConnected(false)
        val snapshot = snapshot()
        val splash = splash(snapshot)
        pumpUntil { splash.uiState.value.startup == StartupState.Ready }
        val firstFrames = mutableListOf<HomeUiState>()
        val home = homeViewModel(snapshot)
        show(firstFrames, home.uiState) { HomeRouteFor(home) }
        composeRule.onNodeWithText("Audiobooks hasn't synced yet").assertExists()
        composeRule.onNodeWithText("You're offline. Connect to the internet to sync this library.").assertExists()
        composeRule.onNodeWithText("Choose another library").assertExists()
        composeRule.onNodeWithContentDescription("Loading your library").assertDoesNotExist()
    }

    @Test
    fun `in offline mode, a library that never synced says offline mode is on from the first frame`() {
        seedLibrary(synced = false)
        connectivity.setConnected(false)
        val inMemory = AppSettingsSnapshot(FakeAppSettingsStore(AppSettings(useOfflineMode = true)), background)
        pumpUntil { inMemory.settings.value != null }
        val snapshot = snapshot()
        val splash = splash(snapshot)
        pumpUntil { splash.uiState.value.startup == StartupState.Ready }
        val firstFrames = mutableListOf<HomeUiState>()
        // as the device's store does, a read of the settings made as Home opens answers only after its first frame
        val home = homeViewModel(snapshot, settingsSnapshot = inMemory)
        show(firstFrames, home.uiState) { HomeRouteFor(home) }
        assertTrue(firstFrames.first().isOfflineMode)
        composeRule.onNodeWithText("Offline mode is on. Turn it off to sync this library.").assertExists()
        composeRule.onNodeWithText("You're offline. Connect to the internet to sync this library.").assertDoesNotExist()
    }

    @Test
    fun `switching to another library shows its Continue Listening at once, offline`() {
        seedLibrary(synced = true)
        seedLectures()
        connectivity.setConnected(false)
        val snapshot = snapshot()
        pumpUntil { snapshot.shelves.value?.content is ScreenState.Content }
        runBlocking { SelectLibraryUseCase(libraries, settings)("lib-2") }
        pumpUntil { snapshot.shelves.value?.selectedLibraryId == "lib-2" }
        val lectures = (snapshot.shelves.value!!.content as ScreenState.Content).value
        assertEquals(listOf("Lecture 2", "Lecture 1"), lectures.continueListening.map { it.title })
        assertEquals(listOf(1_200.0, 600.0), lectures.continueListening.map { it.progressSeconds })
    }

    @Test
    fun `a database that never answers holds the splash for its budget, then Home opens loading, never empty`() {
        val snapshot = snapshot(libraries = NeverAnsweringLibraries(libraries))
        val splash = splash(snapshot)
        pump()
        assertEquals(StartupState.Starting, splash.uiState.value.startup)
        shadowOf(Looper.getMainLooper()).idleFor(BUDGET_MILLIS - 1, TimeUnit.MILLISECONDS)
        assertEquals(StartupState.Starting, splash.uiState.value.startup)
        shadowOf(Looper.getMainLooper()).idleFor(2, TimeUnit.MILLISECONDS)
        assertTrue(splash.uiState.value.startup is StartupState.Ready)
        val firstFrames = mutableListOf<HomeUiState>()
        val home = homeViewModel(snapshot)
        show(firstFrames, home.uiState) { HomeRouteFor(home) }
        assertEquals(ScreenState.Loading, firstFrames.first().content)
        composeRule.onNodeWithContentDescription("Loading your library").assertExists()
        composeRule.onNodeWithText("No audiobook libraries found.").assertDoesNotExist()
    }

    @Test
    fun `the mini player has the last book on Home's first frame, paused where the device left it`() {
        seedLibrary(synced = true)
        seedLastBook()
        val store = SlowLastBookStore(lastBooks)
        val playback = playback(store)
        val readiness = readiness(playback)
        // the app shell makes the mini player's view model while the splash is up
        val nowPlaying = nowPlaying(playback, readiness)
        val snapshot = snapshot()
        val splash = splash(snapshot, lastBook = playback, nowPlaying = readiness)
        pumpUntilShelvesAreRead(snapshot)
        assertEquals(StartupState.Starting, splash.uiState.value.startup)
        store.answer.complete(Unit)
        pumpUntil { splash.uiState.value.startup == StartupState.Ready }
        val firstFrames = mutableListOf<HomeUiState>()
        val miniPlayer = mutableListOf<MiniPlayerFrame>()
        val home = homeViewModel(snapshot)
        show(firstFrames, home.uiState) {
            RecordMiniPlayer(nowPlaying, miniPlayer)
            HomeRouteFor(home)
        }
        assertTrue(firstFrames.first().content is ScreenState.Content)
        val first = miniPlayer.first()
        assertEquals("Book 0001", first.book?.title)
        assertTrue(first.playback.isRestored)
        assertFalse(first.playback.isPlaying || first.playback.isPreparing)
        assertEquals(LAST_BOOK.place.currentTimeSeconds, first.playback.currentBookPositionSeconds, 0.0)
    }

    @Test
    fun `the mini player's first frame shows the chapter for a book with chapters, and the listener's skip lengths`() {
        seedLibrary(synced = true)
        seedChapters()
        seedLastBook()
        runBlocking {
            settings.setSkipBackwardSeconds(5)
            settings.setSkipForwardSeconds(10)
        }
        val playback = playback(lastBooks)
        val readiness = readiness(playback)
        // the mini player's own read of the chapters, slower than the last book's
        val slowDetail = SlowDetail(audiobooks)
        val nowPlaying = nowPlaying(playback, readiness, observeAudiobookDetail = ObserveAudiobookDetailUseCase(slowDetail))
        val snapshot = snapshot()
        val splash = splash(snapshot, lastBook = playback, nowPlaying = readiness)
        pumpUntilShelvesAreRead(snapshot)
        pumpUntil { playback.playbackState.value.audiobook != null }
        assertEquals(StartupState.Starting, splash.uiState.value.startup)
        slowDetail.answer.complete(Unit)
        pumpUntil { splash.uiState.value.startup == StartupState.Ready }
        val firstFrames = mutableListOf<HomeUiState>()
        val miniPlayer = mutableListOf<MiniPlayerFrame>()
        val home = homeViewModel(snapshot)
        show(firstFrames, home.uiState) {
            RecordMiniPlayer(nowPlaying, miniPlayer)
            HomeRouteFor(home)
        }
        val first = miniPlayer.first()
        assertEquals("Book 0001", first.book?.title)
        // 1,234 s is into the second chapter
        assertEquals("The Long Road", first.chapterTitle)
        assertEquals(5, first.skipBackwardSeconds)
        assertEquals(10, first.skipForwardSeconds)
        assertEquals(listOf(first), miniPlayer.distinct())
    }

    @Test
    fun `a mini player whose own reads never answer holds the splash for its budget, then Home opens without it`() {
        seedLibrary(synced = true)
        seedChapters()
        seedLastBook()
        val playback = playback(lastBooks)
        val readiness = readiness(playback)
        // the settings it draws never come off the disk
        val nowPlaying = nowPlaying(playback, readiness, appSettingsStore = NeverAnsweringSettings())
        val snapshot = snapshot()
        val splash = splash(snapshot, lastBook = playback, nowPlaying = readiness)
        pumpUntilShelvesAreRead(snapshot)
        pumpUntil { playback.playbackState.value.audiobook != null }
        assertEquals(StartupState.Starting, splash.uiState.value.startup)
        shadowOf(Looper.getMainLooper()).idleFor(BUDGET_MILLIS - 1, TimeUnit.MILLISECONDS)
        assertEquals(StartupState.Starting, splash.uiState.value.startup)
        shadowOf(Looper.getMainLooper()).idleFor(2, TimeUnit.MILLISECONDS)
        assertTrue(splash.uiState.value.startup is StartupState.Ready)
        val firstFrames = mutableListOf<HomeUiState>()
        val miniPlayer = mutableListOf<MiniPlayerFrame>()
        val home = homeViewModel(snapshot)
        show(firstFrames, home.uiState) {
            RecordMiniPlayer(nowPlaying, miniPlayer)
            HomeRouteFor(home)
        }
        assertTrue(firstFrames.first().content is ScreenState.Content)
        // no mini player drawn with defaults in its place
        assertNull(miniPlayer.first().book)
        assertTrue(playback.playbackState.value.isRestored)
    }

    @Test
    fun `with no last book, Home's first frame has no mini player, and the splash waited only for that read`() {
        seedLibrary(synced = true)
        val store = SlowLastBookStore(lastBooks)
        val playback = playback(store)
        val readiness = readiness(playback)
        val nowPlaying = nowPlaying(playback, readiness)
        val snapshot = snapshot()
        val splash = splash(snapshot, lastBook = playback, nowPlaying = readiness)
        pumpUntilShelvesAreRead(snapshot)
        assertEquals(StartupState.Starting, splash.uiState.value.startup)
        val readAt = SystemClock.uptimeMillis()
        store.answer.complete(Unit)
        pumpUntil { splash.uiState.value.startup == StartupState.Ready }
        // the read found nothing and the splash ended with it, its clock never moving on toward the budget
        assertEquals(readAt, SystemClock.uptimeMillis())
        val firstFrames = mutableListOf<HomeUiState>()
        val miniPlayer = mutableListOf<MiniPlayerFrame>()
        val home = homeViewModel(snapshot)
        show(firstFrames, home.uiState) {
            RecordMiniPlayer(nowPlaying, miniPlayer)
            HomeRouteFor(home)
        }
        assertTrue(firstFrames.first().content is ScreenState.Content)
        assertNull(miniPlayer.first().book)
        assertNull(playback.playbackState.value.audiobook)
    }

    @Test
    fun `a last book that never comes back holds the splash for its budget, then Home opens without it`() {
        seedLibrary(synced = true)
        seedLastBook()
        val playback = playback(SlowLastBookStore(lastBooks))
        val readiness = readiness(playback)
        val nowPlaying = nowPlaying(playback, readiness)
        val snapshot = snapshot()
        val splash = splash(snapshot, lastBook = playback, nowPlaying = readiness)
        pumpUntilShelvesAreRead(snapshot)
        shadowOf(Looper.getMainLooper()).idleFor(BUDGET_MILLIS - 1, TimeUnit.MILLISECONDS)
        assertEquals(StartupState.Starting, splash.uiState.value.startup)
        shadowOf(Looper.getMainLooper()).idleFor(2, TimeUnit.MILLISECONDS)
        assertTrue(splash.uiState.value.startup is StartupState.Ready)
        val firstFrames = mutableListOf<HomeUiState>()
        val miniPlayer = mutableListOf<MiniPlayerFrame>()
        val home = homeViewModel(snapshot)
        show(firstFrames, home.uiState) {
            RecordMiniPlayer(nowPlaying, miniPlayer)
            HomeRouteFor(home)
        }
        assertTrue(firstFrames.first().content is ScreenState.Content)
        assertNull(miniPlayer.first().book)
    }

    @Test
    fun `nothing on the way to the last book asks the server, online, with an expired token and its tracks unknown`() {
        // the device has none of the book's chapters and audio files: playing it would need the server
        seedLibrary(synced = true)
        seedLastBook()
        val store = SlowLastBookStore(lastBooks)
        val playback = playback(store)
        val readiness = readiness(playback)
        val nowPlaying = nowPlaying(playback, readiness)
        val snapshot = snapshot()
        val splash = splash(snapshot, lastBook = playback, nowPlaying = readiness)
        pumpUntilShelvesAreRead(snapshot)
        assertEquals(StartupState.Starting, splash.uiState.value.startup)
        store.answer.complete(Unit)
        pumpUntil { splash.uiState.value.startup == StartupState.Ready }
        assertEquals("Book 0001", nowPlaying.playingAudiobook.value?.title)
        assertTrue(playback.playbackState.value.isRestored)
        // a while on Home, the mini player showing it
        repeat(50) {
            pump()
            Thread.sleep(2)
        }
        assertEquals(0, auth.refreshCalls)
        verify { services wasNot Called }
        coVerify(exactly = 0) { refreshDetail(any(), any()) }
    }

    @Test
    fun `after an expired session, a sign-in to the same account has the last book in the mini player, no relaunch`() {
        seedLibrary(synced = true)
        seedChapters()
        seedLastBook()
        runBlocking {
            settings.setSkipBackwardSeconds(5)
            settings.setSkipForwardSeconds(10)
        }
        val playback = playback(lastBooks)
        val readiness = readiness(playback)
        val nowPlaying = nowPlaying(playback, readiness)
        val snapshot = snapshot()
        val splash = splash(snapshot, lastBook = playback, nowPlaying = readiness)
        pumpUntil { splash.uiState.value.startup == StartupState.Ready }
        // the server turned the session down: the app asks to sign in again, and keeps the account's data
        signOut(splash, playback)
        assertEquals("book-0001", runBlocking { lastBooks.get() }?.audiobookId)
        signIn(SESSION.copy(accessToken = "token-2"))
        pumpUntil { splash.uiState.value.startup == StartupState.Ready }
        val firstFrames = mutableListOf<HomeUiState>()
        val miniPlayer = mutableListOf<MiniPlayerFrame>()
        val home = homeViewModel(snapshot)
        show(firstFrames, home.uiState) {
            RecordMiniPlayer(nowPlaying, miniPlayer)
            HomeRouteFor(home)
        }
        val first = miniPlayer.first()
        assertEquals("Book 0001", first.book?.title)
        assertTrue(first.playback.isRestored)
        assertEquals(LAST_BOOK.place.currentTimeSeconds, first.playback.currentBookPositionSeconds, 0.0)
        assertEquals("The Long Road", first.chapterTitle)
        assertEquals(5, first.skipBackwardSeconds)
        assertEquals(10, first.skipForwardSeconds)
    }

    @Test
    fun `a sign-in as another account has no mini player, once the device has answered for that sign-in`() {
        seedLibrary(synced = true)
        seedLastBook()
        val store = HeldLastBookStore(lastBooks)
        val playback = playback(store)
        val readiness = readiness(playback)
        val nowPlaying = nowPlaying(playback, readiness)
        val snapshot = snapshot()
        val splash = splash(snapshot, lastBook = playback, nowPlaying = readiness)
        pumpUntil { splash.uiState.value.startup == StartupState.Ready }
        signOut(splash, playback)
        val read = store.hold()
        val other = signIn(SESSION.copy(accessToken = "token-2", userId = "user-2", username = "someone"))
        pumpUntil { snapshot.shelves.value?.signInKey == other.signInKey }
        repeat(50) {
            pump()
            Thread.sleep(2)
        }
        // what the device has for this sign-in is still on its way
        assertEquals(StartupState.SignedOut, splash.uiState.value.startup)
        read.complete(Unit)
        pumpUntil { splash.uiState.value.startup == StartupState.Ready }
        val firstFrames = mutableListOf<HomeUiState>()
        val miniPlayer = mutableListOf<MiniPlayerFrame>()
        val home = homeViewModel(snapshot)
        show(firstFrames, home.uiState) {
            RecordMiniPlayer(nowPlaying, miniPlayer)
            HomeRouteFor(home)
        }
        assertTrue(firstFrames.first().content is ScreenState.Content)
        assertTrue(miniPlayer.all { it.book == null })
        assertNull(playback.playbackState.value.audiobook)
        assertNull(runBlocking { lastBooks.get() })
    }

    /**
     * What the mini player draws from on a frame: its book, as the app shell reads it, the player's state, and its
     * first line and skip lengths, as its own state has them.
     */
    private data class MiniPlayerFrame(
        val book: Audiobook?,
        val playback: PlaybackState,
        val chapterTitle: String?,
        val skipBackwardSeconds: Int,
        val skipForwardSeconds: Int,
    )

    @Composable
    private fun RecordMiniPlayer(
        nowPlaying: NowPlayingViewModel,
        frames: MutableList<MiniPlayerFrame>,
    ) {
        // what this composition draws, as the app shell reads it, not what the state holds once the frame is done
        val book = nowPlaying.playingAudiobook.collectAsState().value
        val playback = nowPlaying.playbackState.collectAsState().value
        val state = nowPlaying.uiState.collectAsState().value
        SideEffect {
            frames +=
                MiniPlayerFrame(
                    book = book,
                    playback = playback,
                    chapterTitle = state.currentChapter?.title,
                    skipBackwardSeconds = state.preferences.skipBackwardSeconds,
                    skipForwardSeconds = state.preferences.skipForwardSeconds,
                )
        }
    }

    @Composable
    private fun HomeRouteFor(viewModel: HomeViewModel) {
        HomeRoute(
            onOpenProfile = {},
            onSessionExpired = {},
            onOpenAudiobook = {},
            onOpenPlayer = {},
            onOpenStats = {},
            bottomBarPadding = 0.dp,
            viewModel = viewModel,
        )
    }

    /** Records the state the first composition reads, then shows [content] as the app would. */
    private fun <T> show(
        firstFrames: MutableList<T>,
        state: StateFlow<T>,
        content: @Composable () -> Unit,
    ) {
        composeRule.setContent {
            SideEffect { firstFrames += state.value }
            AbstrakTheme(themePreference = ThemePreference.DARK, animateColors = false) {
                CompositionLocalProvider(
                    LocalSnackbarController provides SnackbarController(),
                    LocalCatalogAvailability provides CatalogAvailability(isOnline = connectivity.isConnected()),
                ) {
                    content()
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun seedLibrary(synced: Boolean) =
        runBlocking {
            database.libraryDao().upsertLibraries(
                listOf(LibraryEntity("lib-1", "Audiobooks", 0, isSelected = true), LibraryEntity("lib-2", "Lectures", 1, false)),
            )
            if (!synced) return@runBlocking
            database.audiobookDao().upsertAudiobooks(
                (1..BOOKS).map { index ->
                    val number = index.toString().padStart(4, '0')
                    AudiobookEntity("book-$number", "lib-1", "Book $number", "Author ${index % 300}", "", null, 36_000L)
                },
            )
            database.bookProgressDao().upsertAll(
                (1..5).map { BookProgressEntity("book-000$it", 600.0, 36_000.0, 600.0 / 36_000.0, false, null, NOW - it * 60_000L) },
            )
            database.librarySyncStateDao().upsert(LibrarySyncStateEntity("lib-1", "SUCCESS", NOW - 2 * HOUR_MILLIS, null))
        }

    /** A second library, synced, with two lectures in progress as the last read of the server's records left them. */
    private fun seedLectures() =
        runBlocking {
            database.audiobookDao().upsertAudiobooks(
                (1..3).map { AudiobookEntity("lecture-$it", "lib-2", "Lecture $it", "Speaker", "", null, 3_600L) },
            )
            database.librarySyncStateDao().upsert(LibrarySyncStateEntity("lib-2", "SUCCESS", NOW - HOUR_MILLIS, null))
            database.bookProgressDao().upsertAll(
                listOf(
                    BookProgressEntity("lecture-1", 600.0, 3_600.0, 600.0 / 3_600.0, false, null, NOW - 2 * HOUR_MILLIS),
                    BookProgressEntity("lecture-2", 1_200.0, 3_600.0, 1_200.0 / 3_600.0, false, null, NOW - HOUR_MILLIS),
                ),
            )
        }

    /** Book 0001 as the account's last book, left just now: a newer place than its one on Continue Listening. */
    private fun seedLastBook() = runBlocking { lastBooks.put(LAST_BOOK) }

    /** Book 0001's chapters, as the device keeps them once its detail was opened. */
    private fun seedChapters() =
        runBlocking {
            val details = database.audiobookDetailDao()
            details.upsertDetail(AudiobookDetailEntity("book-0001", "lib-1", "Book 0001", "Author 1", "", null, 36_000L, null, NOW))
            details.upsertChapters(
                listOf(
                    AudiobookChapterEntity("book-0001", 0, "Opening", 0L, 1_000L),
                    AudiobookChapterEntity("book-0001", 1, "The Long Road", 1_000L, 2_000L),
                    AudiobookChapterEntity("book-0001", 2, "Home Again", 2_000L, 36_000L),
                ),
            )
        }

    private fun snapshot(libraries: LibraryRepository = this.libraries) =
        HomeShelvesSnapshot(
            ObserveHomeShelvesUseCase(
                sessions,
                libraries,
                audiobooks,
                progress,
                connectivity,
                tracker,
                settings,
                WallClock.System,
            ),
            background,
            Dispatchers.Default,
        )

    private fun splash(
        snapshot: HomeShelvesSnapshot,
        lastBook: LastBookRestore = LastBookRestore { },
        nowPlaying: NowPlayingReadiness = readiness(EmptyPlayer.connection()),
    ) = SplashViewModel(
        observeSessionUseCase = ObserveSessionUseCase(sessions),
        logoutUserUseCase =
            LogoutUserUseCase(
                playerLogoutHandler = PlayerLogoutHandler { },
                sessionStore = sessions,
                pendingBookmarksFlusher = PendingBookmarksFlusher { },
                pendingListeningFlusher = PendingListeningFlusher { },
                sessionChangeLock = SessionChangeLock(),
                clearAccountData =
                    ClearAccountDataUseCase(
                        DownloadStore { },
                        CoverArtCache { },
                        LocalCatalogCleaner { },
                        AccountDataLock(),
                        FakeLastBookStore(),
                    ),
            ),
        refreshHomeCatalogUseCase =
            RefreshHomeCatalogUseCase(
                getValidSessionUseCase = validSession(),
                libraryRepository = libraries,
                syncLibraryBooksUseCase = SyncLibraryBooksUseCase(audiobooks) { NOW },
                progressRepository = progress,
                refreshTracker = tracker,
                serverReachability = ServerReachability { false },
            ),
        homeShelves = snapshot,
        listening = listening,
        catalogAvailability =
            CatalogAvailabilitySource(
                connectivity,
                settings,
                DownloadedBooksSnapshot(ObserveDownloadedBooksUseCase(FakeDownloadRepository()), background),
                background,
            ),
        appSettingsStore = settings,
        connectivityObserver = connectivity,
        lastBookRestore = lastBook,
        nowPlaying = nowPlaying,
        applicationScope = background,
        mainDispatcher = Dispatchers.Main.immediate,
    ).also {
        viewModels += it
        it.onThemeLoaded()
    }

    /** Whether the mini player can draw [playback]'s book in full, as the app has it. */
    private fun readiness(playback: PlaybackConnection) = NowPlayingReadiness(playback, settings, context, Dispatchers.Default)

    private fun validSession() = GetValidSessionUseCase(sessions, SessionRefreshCoordinator(sessions, auth))

    /** The session ends as an expired one does, and the app shows it: the sign-in screen, the player stopped. */
    private fun signOut(
        splash: SplashViewModel,
        playback: PlaybackConnection,
    ) {
        runBlocking { sessions.clearSession() }
        pumpUntil { splash.uiState.value.startup == StartupState.SignedOut && playback.playbackState.value.audiobook == null }
        // and a while after, for anything the stop set off
        repeat(50) {
            pump()
            Thread.sleep(2)
        }
    }

    /** Signs in as the sign-in screen does: another account's data goes first, the same account's stays. */
    private fun signIn(session: LoginSession): LoginSession =
        runBlocking {
            val saved = testSaveSessionUseCase(sessions, lastBookStore = lastBooks)(session)
            (saved as SaveSessionResult.Saved).session
        }

    /** The player as a new process makes it: it brings the last book back from [lastBookStore] at once. */
    private fun playback(lastBookStore: LastBookStore) =
        PlaybackConnection(
            getValidSessionUseCase = validSession(),
            calculator = PlaybackPositionCalculator(),
            preparePlayback = mockk(),
            resolveResumePosition = mockk(),
            savePlaybackProgress = mockk(),
            recordListening = mockk(),
            controllerConnector = NoPlaybackService,
            connectionScope = playbackScope,
            observeSessionUseCase = ObserveSessionUseCase(sessions),
            clock = WallClock.System,
            appSettingsStore = settings,
            deleteFinishedChapterDownloads = mockk(),
            resolveLocalTracks = mockk(),
            observeBookDownloads = mockk(),
            observeBookProgress = ObserveBookProgressUseCase(progress),
            connectivityObserver = connectivity,
            progressReadOrder = ProgressReadOrder(),
            restoreLastBook = RestoreLastBookUseCase(lastBookStore, sessions, audiobooks, progress),
            lastBookStore = lastBookStore,
            chapterNavigator = ChapterNavigator(PlaybackPositionCalculator()),
            coverArtCache = CoverArtCache { },
            localNetworkAccess = FakeLocalNetworkAccess(),
            streamHealth = StreamHealth(playbackScope),
            names = EnglishNames,
        )

    /** The mini player's view model, made as the app shell makes it: at once, while the splash is up. */
    private fun nowPlaying(
        playback: PlaybackConnection,
        readiness: NowPlayingReadiness,
        appSettingsStore: AppSettingsStore = settings,
        observeAudiobookDetail: ObserveAudiobookDetailUseCase = ObserveAudiobookDetailUseCase(audiobooks),
    ) = NowPlayingViewModel(
        playbackConnection = playback,
        observeAudiobookDetail = observeAudiobookDetail,
        refreshAudiobookDetail = refreshDetail,
        appSettingsStore = appSettingsStore,
        snackbar = SnackbarController(),
        bookmarks =
            BookmarkInteractions(
                observe = ObserveBookmarksUseCase(FakeBookmarkRepository()),
                add = mockk(),
                rename = mockk(),
                delete = mockk(),
                restore = mockk(),
                refresh = mockk(relaxed = true),
            ),
        chapterDownloads =
            ChapterDownloads(ObserveBookDownloadsUseCase(FakeDownloadRepository()), mockk(), mockk(), mockk(), DownloadScopeCalculator()),
        readiness = readiness,
        localNetworkPrompt = LocalNetworkPrompt(SnackbarController(), FakeLocalNetworkAccess()),
        appScope = background,
        mainDispatcher = Dispatchers.Main.immediate,
        observeSession = ObserveSessionUseCase(sessions),
        positionCalculator = PlaybackPositionCalculator(),
    ).also { viewModels += it }

    private fun homeViewModel(
        snapshot: HomeShelvesSnapshot,
        settingsSnapshot: AppSettingsSnapshot = AppSettingsSnapshot(FakeAppSettingsStore(), background),
    ): HomeViewModel {
        val playback = mockk<PlaybackConnection>(relaxUnitFun = true)
        every { playback.playbackState } returns MutableStateFlow(PlaybackState())
        return HomeViewModel(
            observeSession = ObserveSessionUseCase(sessions),
            homeShelves = snapshot,
            listening = listening,
            settingsSnapshot = settingsSnapshot,
            catalogRefresher = catalogRefresher(settingsSnapshot),
            playbackConnection = playback,
        ).also { viewModels += it }
    }

    private fun libraryViewModel(
        snapshot: HomeShelvesSnapshot,
        settingsStore: AppSettingsStore = FakeAppSettingsStore(),
        settingsSnapshot: AppSettingsSnapshot = AppSettingsSnapshot(settingsStore, background),
    ) = LibraryViewModel(
        homeShelves = snapshot,
        settingsSnapshot = settingsSnapshot,
        appSettingsStore = settingsStore,
        catalogRefresher = catalogRefresher(settingsSnapshot),
    ).also { viewModels += it }

    private fun catalogRefresher(settingsSnapshot: AppSettingsSnapshot) =
        CatalogRefresher(
            refreshCatalog = mockk(),
            refreshListeningStats = mockk(),
            selectLibrary = SelectLibraryUseCase(libraries, settings),
            settingsSnapshot = settingsSnapshot,
            snackbar = SnackbarController(),
            localNetworkPrompt = LocalNetworkPrompt(SnackbarController(), FakeLocalNetworkAccess()),
        )

    /** Runs what the main thread has, while Room and the mapping run on their own threads, until [done]. */
    private fun pumpUntil(done: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!done()) {
            check(System.nanoTime() < deadline) { "Timed out" }
            pump()
            Thread.sleep(1)
        }
    }

    private fun pump() = shadowOf(Looper.getMainLooper()).idle()

    /** Until Home's shelves are read, and a while after: with nothing else to wait for, the splash has ended by then. */
    private fun pumpUntilShelvesAreRead(snapshot: HomeShelvesSnapshot) {
        pumpUntil { snapshot.shelves.value?.content is ScreenState.Content }
        repeat(50) {
            pump()
            Thread.sleep(2)
        }
    }

    private fun elapsedMillis(startedAtNanos: Long) = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAtNanos)

    private companion object {
        const val BOOKS = 1_500
        const val HOUR_MILLIS = 3_600_000L
        const val BUDGET_MILLIS = 3_000L
        val NOW = System.currentTimeMillis()
        val SESSION =
            LoginSession(
                accessToken = "token",
                refreshToken = "refresh-token",
                userId = "user-1",
                username = "demo",
                baseUrl = "https://example.com",
                signInId = "sign-in-1",
            )
        val LAST_BOOK = LastBook(SESSION.accountKey, "lib-1", "book-0001", PlaybackProgress(1_234.0, 36_000.0, false, NOW))
    }
}

/** The device's last book store, its read held until [answer] completes: a slow disk. */
private class SlowLastBookStore(
    private val store: LastBookStore,
) : LastBookStore by store {
    val answer = CompletableDeferred<Unit>()

    override suspend fun get(): LastBook? {
        answer.await()
        return store.get()
    }
}

/** The device's last book store, whose reads from a moment on wait for the gate [hold] returns: a slow disk. */
private class HeldLastBookStore(
    private val store: LastBookStore,
) : LastBookStore by store {
    @Volatile private var gate: CompletableDeferred<Unit>? = null

    fun hold(): CompletableDeferred<Unit> = CompletableDeferred<Unit>().also { gate = it }

    override suspend fun get(): LastBook? {
        gate?.await()
        return store.get()
    }
}

/** No playback service here: the last book shows with nothing loaded, which needs none. */
private object NoPlaybackService : MediaControllerConnector {
    override suspend fun connect(onDisconnected: () -> Unit): Player? = null
}

/** A server that would take 45 seconds to refresh a token. */
private class SlowAuthRepository : AuthRepository {
    var refreshCalls = 0

    override suspend fun login(
        baseUrl: String,
        username: String,
        password: String,
    ): LoginResult = LoginResult.Success(LoginData("token", "refresh-token", "user-1"))

    override suspend fun refreshSession(
        baseUrl: String,
        refreshToken: String,
    ): LoginResult {
        refreshCalls++
        delay(45_000)
        return LoginResult.Success(LoginData("token-2", "refresh-token", "user-1"))
    }
}

/** The device's catalog, whose books' details wait for [answer]: a slow disk under one read. */
private class SlowDetail(
    private val inner: AudiobookRepository,
) : AudiobookRepository by inner {
    val answer = CompletableDeferred<Unit>()

    override fun observeAudiobookDetail(
        libraryId: String,
        audiobookId: String,
    ): Flow<AudiobookDetail?> =
        flow {
            answer.await()
            emitAll(inner.observeAudiobookDetail(libraryId, audiobookId))
        }
}

/** No player here: nothing is in it. */
private object EmptyPlayer {
    fun connection(): PlaybackConnection = mockk { every { playbackState } returns MutableStateFlow(PlaybackState()) }
}

/** A settings file that never comes off the disk. */
private class NeverAnsweringSettings(
    inner: AppSettingsStore = FakeAppSettingsStore(),
) : AppSettingsStore by inner {
    override val settings: Flow<AppSettings> = flow { awaitCancellation() }
}

/** A database whose library query never answers. */
private class NeverAnsweringLibraries(
    inner: LibraryRepository,
) : LibraryRepository by inner {
    override fun observeLibraries(): Flow<List<AudiobookLibrary>> = flow { awaitCancellation() }
}

/** A settings store whose reads never answer: one made after the app read its settings into memory. */
private object SettingsReadLater : AppSettingsStore by FakeAppSettingsStore() {
    override val settings: Flow<AppSettings> = flow { awaitCancellation() }
}
