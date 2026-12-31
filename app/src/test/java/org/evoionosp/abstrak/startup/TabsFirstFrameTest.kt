package org.evoionosp.abstrak.startup

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.evoionosp.abstrak.closeAfter
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookDetailEntity
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookEntity
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookTrackEntity
import org.evoionosp.abstrak.data.audiobook.repository.AudiobookRepositoryImpl
import org.evoionosp.abstrak.data.audiobook.repository.ProgressRepositoryImpl
import org.evoionosp.abstrak.data.download.file.DownloadFileStore
import org.evoionosp.abstrak.data.download.local.entity.TrackDownloadEntity
import org.evoionosp.abstrak.data.download.repository.DownloadRepositoryImpl
import org.evoionosp.abstrak.data.library.local.db.AbstrakDatabase
import org.evoionosp.abstrak.data.library.local.entity.LibraryEntity
import org.evoionosp.abstrak.data.library.local.entity.LibrarySyncStateEntity
import org.evoionosp.abstrak.data.library.remote.api.AudiobookshelfLibraryServiceFactory
import org.evoionosp.abstrak.data.library.repository.LibraryRepositoryImpl
import org.evoionosp.abstrak.data.storage.StorageMeter
import org.evoionosp.abstrak.domain.catalog.CatalogRefreshTracker
import org.evoionosp.abstrak.domain.catalog.usecase.ObserveHomeShelvesUseCase
import org.evoionosp.abstrak.domain.catalog.usecase.RefreshLibraryCatalogsUseCase
import org.evoionosp.abstrak.domain.download.model.DownloadStatus
import org.evoionosp.abstrak.domain.download.model.StorageUsage
import org.evoionosp.abstrak.domain.download.usecase.GetStorageUsageUseCase
import org.evoionosp.abstrak.domain.download.usecase.ObserveDownloadedBooksUseCase
import org.evoionosp.abstrak.domain.library.usecase.ObserveSelectedLibraryUseCase
import org.evoionosp.abstrak.domain.search.usecase.SearchAudiobooksUseCase
import org.evoionosp.abstrak.domain.server.ServerReachability
import org.evoionosp.abstrak.domain.session.AccountDataLock
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.testing.FakeAppSettingsStore
import org.evoionosp.abstrak.domain.testing.FakeConnectivityObserver
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.domain.time.WallClock
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakTheme
import org.evoionosp.abstrak.presentation.designsystem.theme.ThemePreference
import org.evoionosp.abstrak.presentation.downloads.DownloadsRoute
import org.evoionosp.abstrak.presentation.downloads.DownloadsUiState
import org.evoionosp.abstrak.presentation.downloads.DownloadsViewModel
import org.evoionosp.abstrak.presentation.search.SearchResults
import org.evoionosp.abstrak.presentation.search.SearchRoute
import org.evoionosp.abstrak.presentation.search.SearchUiState
import org.evoionosp.abstrak.presentation.search.SearchViewModel
import org.evoionosp.abstrak.presentation.settings.StorageDownloadsRoute
import org.evoionosp.abstrak.presentation.settings.StorageDownloadsUiState
import org.evoionosp.abstrak.presentation.settings.StorageDownloadsViewModel
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogAvailability
import org.evoionosp.abstrak.presentation.ui.catalog.HomeShelvesSnapshot
import org.evoionosp.abstrak.presentation.ui.catalog.LocalCatalogAvailability
import org.evoionosp.abstrak.presentation.ui.download.DownloadedBooksSnapshot
import org.evoionosp.abstrak.presentation.ui.message.LocalSnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.evoionosp.abstrak.presentation.ui.settings.AppSettingsSnapshot
import org.evoionosp.abstrak.presentation.ui.state.ScreenState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The first frames of the Downloads tab, the storage page and Search, over a real Room database: each starts from
 * what the app already holds in memory (the downloads, the settings, Home's shelves), read as the splash reads them,
 * so it draws its final state at once.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TabsFirstFrameTest {
    @get:Rule
    val composeRule = createComposeRule()

    @get:Rule
    val files = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val database = Room.inMemoryDatabaseBuilder(context, AbstrakDatabase::class.java).build()
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val connectivity = FakeConnectivityObserver(initiallyConnected = true)
    private val settings = FakeAppSettingsStore()
    private val sessions = FakeSessionStore(SESSION)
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
    private val downloads by lazy {
        DownloadRepositoryImpl(
            trackDownloadDao = database.trackDownloadDao(),
            audiobookDetailDao = database.audiobookDetailDao(),
            fileStore = DownloadFileStore(downloadRoot),
            storageMeter = StorageMeter(cacheDir = files.newFolder("cache"), downloadRoot = downloadRoot),
            scheduler = mockk(relaxed = true),
            recovery = mockk(),
            sessionStore = sessions,
            accountDataLock = AccountDataLock(),
            ioDispatcher = Dispatchers.IO,
            applicationScope = background,
        )
    }
    private val downloadRoot by lazy { files.newFolder("downloads") }
    private val viewModels = mutableListOf<ViewModel>()

    @After
    fun tearDown() {
        database.closeAfter(viewModels.map { it.viewModelScope } + background)
    }

    @Test
    fun `the Downloads tab's first frame lists the downloads, with no placeholder or empty copy`() {
        seedDownload()
        val downloaded = downloadedBooks()
        val viewModel = DownloadsViewModel(downloaded, mockk(), Dispatchers.Default, SnackbarController())
        viewModels += viewModel
        val firstFrames = mutableListOf<DownloadsUiState>()
        show({ firstFrames += viewModel.uiState.value }) {
            DownloadsRoute(onOpenStorageSettings = {}, onOpenAudiobook = {}, bottomBarPadding = 0.dp, viewModel = viewModel)
        }
        assertEquals(listOf("Dune"), firstFrames.first().books.map { it.audiobook.title })
        composeRule.onNodeWithText("Dune").assertExists()
        composeRule.onNodeWithContentDescription("Loading your downloads").assertDoesNotExist()
        composeRule.onNodeWithText("No downloads yet").assertDoesNotExist()
    }

    @Test
    fun `the storage page's first frame has its switches and downloads, with placeholders where the figures go`() {
        seedDownload()
        val inMemory = settingsSnapshot()
        val downloaded = downloadedBooks()
        // a disk that takes its time to measure
        val usage = mockk<GetStorageUsageUseCase>()
        val measured = CompletableDeferred<StorageUsage>()
        every { usage() } returns flow { emit(measured.await()) }
        val viewModel = StorageDownloadsViewModel(settings, mockk(), inMemory, downloaded, usage, SnackbarController())
        viewModels += viewModel
        val firstFrames = mutableListOf<StorageDownloadsUiState>()
        show({ firstFrames += viewModel.uiState.value }) {
            StorageDownloadsRoute(onBackClick = {}, viewModel = viewModel)
        }
        val first = firstFrames.first()
        assertTrue(first.isLoaded)
        assertEquals(listOf("Dune"), first.downloadedBookTitles)
        assertNull(first.storage)
        composeRule.onNodeWithText("Download over Wi-Fi only").assertExists()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(1)
        composeRule.onNodeWithContentDescription("Measuring storage", substring = true).assertExists()
        val clearAll = composeRule.onNodeWithText("Clear all downloaded media")
        clearAll.assertIsEnabled()
        val clearAllTop = clearAll.getUnclippedBoundsInRoot().top
        measured.complete(StorageUsage(downloadsBytes = 5_000_000, cacheBytes = 1_000_000, deviceFreeBytes = 20_000_000_000))
        pumpUntil { viewModel.uiState.value.storage != null }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Measuring storage", substring = true).assertDoesNotExist()
        // the figures land where their placeholders were
        assertEquals(clearAllTop, composeRule.onNodeWithText("Clear all downloaded media").getUnclippedBoundsInRoot().top)
    }

    @Test
    fun `Search's first frame with nothing typed is its idle copy, in the scope of the settings`() {
        seedLibrary()
        val inMemory = settingsSnapshot()
        val shelves = HomeShelvesSnapshot(observeHomeShelves(), background, Dispatchers.Default)
        pumpUntil { shelves.shelves.value?.content is ScreenState.Content }
        val refresh = mockk<RefreshLibraryCatalogsUseCase>()
        every { refresh() } returns emptyFlow()
        val viewModel =
            SearchViewModel(
                savedStateHandle = SavedStateHandle(),
                searchAudiobooks = SearchAudiobooksUseCase(audiobooks, libraries, settings, Dispatchers.Default),
                observeSelectedLibrary = ObserveSelectedLibraryUseCase(libraries),
                settingsSnapshot = inMemory,
                homeShelves = shelves,
                refreshLibraryCatalogs = refresh,
                defaultDispatcher = Dispatchers.Default,
            )
        viewModels += viewModel
        val firstFrames = mutableListOf<SearchUiState>()
        show({ firstFrames += viewModel.uiState.value }) {
            SearchRoute(onOpenSettings = {}, onOpenAudiobook = {}, bottomBarPadding = 0.dp, viewModel = viewModel)
        }
        assertEquals(SearchResults.Idle, firstFrames.first().results)
        assertEquals(true, firstFrames.first().searchAllLibraries)
        composeRule.onNodeWithText("Find a book").assertExists()
        composeRule.onNodeWithText("Search by title or author across all your libraries.").assertExists()
    }

    private fun show(
        onFirstFrame: () -> Unit,
        content: @Composable () -> Unit,
    ) {
        var recorded = false
        composeRule.setContent {
            SideEffect {
                if (!recorded) onFirstFrame()
                recorded = true
            }
            AbstrakTheme(themePreference = ThemePreference.DARK, animateColors = false) {
                CompositionLocalProvider(
                    LocalSnackbarController provides SnackbarController(),
                    LocalCatalogAvailability provides CatalogAvailability(isOnline = true),
                ) {
                    content()
                }
            }
        }
        composeRule.waitForIdle()
    }

    /** The downloads as the app holds them once the splash has waited for them. */
    private fun downloadedBooks(): DownloadedBooksSnapshot =
        DownloadedBooksSnapshot(ObserveDownloadedBooksUseCase(downloads), background).also { snapshot ->
            pumpUntil { snapshot.books.value != null }
        }

    /** The settings as the app holds them once the theme has waited for them. */
    private fun settingsSnapshot(): AppSettingsSnapshot =
        AppSettingsSnapshot(settings, background).also { snapshot -> pumpUntil { snapshot.settings.value != null } }

    private fun observeHomeShelves() =
        ObserveHomeShelvesUseCase(
            sessions,
            libraries,
            audiobooks,
            progress,
            connectivity,
            CatalogRefreshTracker(),
            settings,
            WallClock.System,
        )

    private fun seedLibrary() =
        runBlocking {
            database.libraryDao().upsertLibraries(listOf(LibraryEntity("lib-1", "Audiobooks", 0, isSelected = true)))
            database.audiobookDao().upsertAudiobooks(
                listOf(AudiobookEntity("dune", "lib-1", "Dune", "Frank Herbert", "", null, 36_000L)),
            )
            database.librarySyncStateDao().upsert(LibrarySyncStateEntity("lib-1", "SUCCESS", NOW, null))
        }

    /** A book downloaded whole, its one file on the disk. */
    private fun seedDownload() =
        runBlocking {
            val file = File(downloadRoot, "dune-0.mp3").apply { writeBytes(ByteArray(5_000)) }
            database.audiobookDetailDao().upsertDetail(
                AudiobookDetailEntity("dune", "lib-1", "Dune", "Frank Herbert", "", null, 36_000L, null, NOW),
            )
            database.audiobookDetailDao().upsertTracks(
                listOf(AudiobookTrackEntity("dune", 0, 0L, 36_000L, "Track", "https://example.com/file/123", "audio/mpeg")),
            )
            database.trackDownloadDao().upsertAll(
                listOf(
                    TrackDownloadEntity(
                        audiobookId = "dune",
                        trackIndex = 0,
                        status = DownloadStatus.COMPLETED.name,
                        bytesDownloaded = 5_000L,
                        totalBytes = 5_000L,
                        localPath = file.absolutePath,
                        updatedAtMillis = NOW,
                    ),
                ),
            )
        }

    /** Runs what the main thread has, while Room runs on its own threads, until [done]. */
    private fun pumpUntil(done: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!done()) {
            check(System.nanoTime() < deadline) { "Timed out" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(1)
        }
    }

    private companion object {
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
    }
}
