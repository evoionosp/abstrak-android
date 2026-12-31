package org.evoionosp.abstrak.presentation.player
import android.util.Log
import androidx.lifecycle.ViewModelStore
import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookDetail
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookTrack
import org.evoionosp.abstrak.domain.audiobook.playback.PlaybackPositionCalculator
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveAudiobookDetailUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.RefreshAudiobookDetailUseCase
import org.evoionosp.abstrak.domain.bookmark.model.Bookmark
import org.evoionosp.abstrak.domain.bookmark.repository.BookmarkRepository
import org.evoionosp.abstrak.domain.bookmark.usecase.AddBookmarkUseCase
import org.evoionosp.abstrak.domain.bookmark.usecase.DeleteBookmarkUseCase
import org.evoionosp.abstrak.domain.bookmark.usecase.ObserveBookmarksUseCase
import org.evoionosp.abstrak.domain.bookmark.usecase.RefreshBookmarksUseCase
import org.evoionosp.abstrak.domain.bookmark.usecase.RenameBookmarkUseCase
import org.evoionosp.abstrak.domain.bookmark.usecase.RestoreBookmarkUseCase
import org.evoionosp.abstrak.domain.bookmark.usecase.SchedulePendingBookmarkSyncUseCase
import org.evoionosp.abstrak.domain.bookmark.usecase.SyncBookmarksUseCase
import org.evoionosp.abstrak.domain.download.DownloadScopeCalculator
import org.evoionosp.abstrak.domain.download.model.DownloadStatus
import org.evoionosp.abstrak.domain.download.model.TrackDownload
import org.evoionosp.abstrak.domain.download.usecase.CancelChapterDownloadResult
import org.evoionosp.abstrak.domain.download.usecase.CancelChapterDownloadUseCase
import org.evoionosp.abstrak.domain.download.usecase.DeleteChapterDownloadResult
import org.evoionosp.abstrak.domain.download.usecase.DeleteChapterDownloadUseCase
import org.evoionosp.abstrak.domain.download.usecase.DownloadChapterResult
import org.evoionosp.abstrak.domain.download.usecase.DownloadChapterUseCase
import org.evoionosp.abstrak.domain.download.usecase.ObserveBookDownloadsUseCase
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.SessionStore
import org.evoionosp.abstrak.domain.session.usecase.GetCurrentSessionUseCase
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.session.usecase.ObserveSessionUseCase
import org.evoionosp.abstrak.domain.settings.AppSettings
import org.evoionosp.abstrak.domain.settings.AppSettingsStore
import org.evoionosp.abstrak.domain.testing.EnglishNames
import org.evoionosp.abstrak.domain.testing.FakeAppSettingsStore
import org.evoionosp.abstrak.domain.testing.FakeAudiobookRepository
import org.evoionosp.abstrak.domain.testing.FakeBookmarkRepository
import org.evoionosp.abstrak.domain.testing.FakeBookmarkSyncScheduler
import org.evoionosp.abstrak.domain.testing.FakeDownloadRepository
import org.evoionosp.abstrak.domain.testing.FakeLocalNetworkAccess
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.domain.testing.testAudiobook
import org.evoionosp.abstrak.domain.time.WallClock
import org.evoionosp.abstrak.playback.PlaybackConnection
import org.evoionosp.abstrak.playback.PlaybackFailure
import org.evoionosp.abstrak.playback.PlaybackNotice
import org.evoionosp.abstrak.playback.PlaybackState
import org.evoionosp.abstrak.playback.PlaybackStatus
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.snackbar.SnackbarType
import org.evoionosp.abstrak.presentation.testing.CapturingTree
import org.evoionosp.abstrak.presentation.ui.book.PlayFrom
import org.evoionosp.abstrak.presentation.ui.bookmark.BookmarkInteractions
import org.evoionosp.abstrak.presentation.ui.download.ChapterDownloadAction
import org.evoionosp.abstrak.presentation.ui.download.ChapterDownloads
import org.evoionosp.abstrak.presentation.ui.download.DeleteDownloadTarget
import org.evoionosp.abstrak.presentation.ui.download.DownloadButtonStatus
import org.evoionosp.abstrak.presentation.ui.localnetwork.LocalNetworkPrompt
import org.evoionosp.abstrak.presentation.ui.message.ShownErrors
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarMessage
import org.evoionosp.abstrak.presentation.ui.message.UiText
import org.evoionosp.abstrak.presentation.ui.nowplaying.NowPlayingReadiness
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import timber.log.Timber

@OptIn(ExperimentalCoroutinesApi::class)
class NowPlayingViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `chapter target prefers the current chapter end`() {
        val chapters =
            listOf(
                AudiobookChapter(title = "A", startInSeconds = 0, endInSeconds = 100),
                AudiobookChapter(title = "B", startInSeconds = 100, endInSeconds = 200),
                AudiobookChapter(title = "C", startInSeconds = 200, endInSeconds = null),
            )
        assertEquals(100.0, sleepChapterTargetSeconds(chapters, 50.0, 300.0))
        assertEquals(200.0, sleepChapterTargetSeconds(chapters, 150.0, 300.0))
    }

    @Test
    fun `chapter target falls back to next start then book end`() {
        val chapters =
            listOf(
                AudiobookChapter(title = "A", startInSeconds = 0, endInSeconds = null),
                AudiobookChapter(title = "B", startInSeconds = 100, endInSeconds = null),
            )
        assertEquals(100.0, sleepChapterTargetSeconds(chapters, 50.0, 300.0))
        assertEquals(300.0, sleepChapterTargetSeconds(chapters, 150.0, 300.0))
        assertEquals(300.0, sleepChapterTargetSeconds(emptyList(), 10.0, 300.0))
    }

    @Test
    fun `chapter target skips stale ends and nulls past the end`() {
        val chapters =
            listOf(
                AudiobookChapter(title = "A", startInSeconds = 0, endInSeconds = 40),
            )
        assertEquals(300.0, sleepChapterTargetSeconds(chapters, 50.0, 300.0))
        assertNull(sleepChapterTargetSeconds(chapters, 300.0, 300.0))
        assertNull(sleepChapterTargetSeconds(emptyList(), 10.0, 0.0))
    }

    @Test
    fun `play pause pauses a book buffering to play and plays a paused one`() =
        runTest {
            val playback = MutableStateFlow(PlaybackState(status = PlaybackStatus.BUFFERING))
            val connection = mockk<PlaybackConnection>(relaxUnitFun = true)
            every { connection.playbackState } returns playback
            val viewModel = viewModel(connection)
            viewModel.togglePlayPause()
            verify(exactly = 1) { connection.pause() }
            playback.value = PlaybackState()
            viewModel.togglePlayPause()
            verify(exactly = 1) { connection.play() }
        }

    @Test
    fun `the listener's now playing preferences reach the ui state`() =
        runTest {
            val connection = mockk<PlaybackConnection>(relaxUnitFun = true)
            every { connection.playbackState } returns MutableStateFlow(PlaybackState())
            val settings =
                FakeAppSettingsStore(
                    AppSettings(
                        showNowPlayingBookProgress = true,
                        useWavySeekBar = false,
                        skipBackwardSeconds = 10,
                        skipForwardSeconds = 45,
                    ),
                )
            val viewModel = viewModel(connection, appSettingsStore = settings)
            backgroundScope.launch { viewModel.uiState.collect {} }
            advanceUntilIdle()
            assertEquals(
                PlayerPreferences(showBookProgress = true, wavySeekBar = false, skipBackwardSeconds = 10, skipForwardSeconds = 45),
                viewModel.uiState.value.preferences,
            )
            settings.setUseWavySeekBar(true)
            advanceUntilIdle()
            assertEquals(true, viewModel.uiState.value.preferences.wavySeekBar)
        }

    @Test
    fun `the skip buttons skip by the listener's chosen lengths`() =
        runTest {
            val connection = mockk<PlaybackConnection>(relaxUnitFun = true)
            every { connection.playbackState } returns MutableStateFlow(PlaybackState())
            val settings = FakeAppSettingsStore(AppSettings(skipBackwardSeconds = 5, skipForwardSeconds = 45))
            val viewModel = viewModel(connection, appSettingsStore = settings)
            advanceUntilIdle()
            viewModel.seekBackward()
            viewModel.seekForward()
            verify(exactly = 1) { connection.seekBackward(5_000L) }
            verify(exactly = 1) { connection.seekForward(45_000L) }
            settings.setSkipForwardSeconds(10)
            advanceUntilIdle()
            viewModel.seekForward()
            verify(exactly = 1) { connection.seekForward(10_000L) }
        }

    @Test
    fun `by default it skips 15 seconds back and 30 forward`() =
        runTest {
            val connection = mockk<PlaybackConnection>(relaxUnitFun = true)
            every { connection.playbackState } returns MutableStateFlow(PlaybackState())
            val viewModel = viewModel(connection)
            advanceUntilIdle()
            viewModel.seekBackward()
            viewModel.seekForward()
            verify(exactly = 1) { connection.seekBackward(15_000L) }
            verify(exactly = 1) { connection.seekForward(30_000L) }
        }

    @Test
    fun `adding a bookmark marks the second playback is at, titled after the chapter, with Rename on the snackbar`() =
        runTest {
            val (connection, observe) = playingBook(positionSeconds = 252.6)
            val bookmarks = FakeBookmarkRepository()
            val snackbar = SnackbarController()
            val viewModel = viewModel(connection, observe, snackbar = snackbar, bookmarkRepository = bookmarks)
            backgroundScope.launch { viewModel.uiState.collect {} }
            advanceUntilIdle()
            val added = Bookmark("book-1", 252.0, "Chapter 1 · 4:12", NOW_MILLIS)
            // messages go to whoever is showing them then, so listen first
            viewModel.bookmarkMessages.test {
                viewModel.addBookmark()
                advanceUntilIdle()
                assertEquals(listOf(added), viewModel.uiState.value.bookmarks)
                val message = awaitItem()
                assertEquals(UiText.Resource(R.string.bookmark_added), message.text)
                assertEquals(SnackbarType.SUCCESS, message.type)
                assertEquals(UiText.Resource(R.string.bookmark_rename), message.action?.label)
                message.action?.onAction?.invoke()
            }
            advanceUntilIdle()
            assertEquals(added, viewModel.uiState.value.bookmarkToRename)
        }

    @Test
    fun `adding a bookmark while the book loads adds nothing and says it's still loading`() =
        runTest {
            val book = testAudiobook(id = "book-1").copy(title = "Dune")
            val connection = mockk<PlaybackConnection>(relaxUnitFun = true)
            every { connection.playbackState } returns
                MutableStateFlow(PlaybackState(audiobook = book, status = PlaybackStatus.PREPARING, currentBookPositionSeconds = 30.0))
            val observe = mockk<ObserveAudiobookDetailUseCase>()
            every { observe(any(), any()) } returns flowOf(null)
            val bookmarks = FakeBookmarkRepository()
            val viewModel = viewModel(connection, observe, bookmarkRepository = bookmarks)
            advanceUntilIdle()
            viewModel.bookmarkMessages.test {
                viewModel.addBookmark()
                advanceUntilIdle()
                assertEquals(SnackbarMessage(UiText.Resource(R.string.bookmark_book_loading)), awaitItem())
            }
            assertEquals(emptyList<Bookmark>(), bookmarks.bookmarks.value)
        }

    @Test
    fun `adding where the second already has a bookmark says so and adds nothing`() =
        runTest {
            val (connection, observe) = playingBook(positionSeconds = 252.2)
            val existing = Bookmark("book-1", 252.0, "Mine", 1L)
            val bookmarks = FakeBookmarkRepository(listOf(existing))
            val snackbar = SnackbarController()
            val viewModel = viewModel(connection, observe, snackbar = snackbar, bookmarkRepository = bookmarks)
            advanceUntilIdle()
            viewModel.bookmarkMessages.test {
                viewModel.addBookmark()
                advanceUntilIdle()
                assertEquals(listOf(existing), bookmarks.bookmarks.value)
                assertEquals(SnackbarMessage(UiText.Resource(R.string.bookmark_already_here), SnackbarType.INFO), awaitItem())
            }
        }

    @Test
    fun `a bookmark the device couldn't store says so, and its cause is logged`() =
        runTest {
            val (connection, observe) = playingBook(positionSeconds = 252.6)
            val diskFull = IllegalStateException("disk full")
            val bookmarks = FakeBookmarkRepository().apply { addFailsWith = diskFull }
            val viewModel = viewModel(connection, observe, bookmarkRepository = bookmarks)
            advanceUntilIdle()
            val logged = CapturingTree().also(Timber::plant)
            try {
                viewModel.bookmarkMessages.test {
                    viewModel.addBookmark()
                    advanceUntilIdle()
                    assertEquals(SnackbarMessage(UiText.Resource(R.string.bookmark_not_saved), SnackbarType.ERROR), awaitItem())
                }
                val entry = logged.entries.single { it.priority >= Log.WARN }
                assertEquals(Log.WARN, entry.priority)
                assertEquals("Adding a bookmark to book-1 failed", entry.message.lines().first())
                assertSame(diskFull, entry.throwable)
            } finally {
                Timber.uproot(logged)
            }
        }

    @Test
    fun `only the playing book's bookmarks show, and opening one seeks there`() =
        runTest {
            val (connection, observe) = playingBook(positionSeconds = 10.0)
            val mine = Bookmark("book-1", 42.0, "Here", 1L)
            val bookmarks = FakeBookmarkRepository(listOf(mine, Bookmark("other", 5.0, "Elsewhere", 1L)))
            val viewModel = viewModel(connection, observe, bookmarkRepository = bookmarks)
            backgroundScope.launch { viewModel.uiState.collect {} }
            advanceUntilIdle()
            assertEquals(listOf(mine), viewModel.uiState.value.bookmarks)
            viewModel.openBookmark(mine)
            advanceUntilIdle()
            // ten seconds in, so going there would replace the listener's place: it asks first
            assertEquals(PlayFrom.AtBookmark(mine), viewModel.uiState.value.pendingPlayFrom)
            verify(exactly = 0) { connection.seekToBookSeconds(any(), any()) }
            viewModel.confirmPlayFrom()
            advanceUntilIdle()
            verify(exactly = 1) { connection.seekToBookSeconds(42.0, "book-1") }
            assertNull(viewModel.uiState.value.pendingPlayFrom)
            viewModel.openBookmark(Bookmark("other", 5.0, "Elsewhere", 1L))
            advanceUntilIdle()
            assertNull(viewModel.uiState.value.pendingPlayFrom)
            verify(exactly = 0) { connection.seekToBookSeconds(5.0, any()) }
        }

    @Test
    fun `a new book never shows the last book's bookmarks or rename dialog`() =
        runTest {
            val (connection, observe) = playingBook(positionSeconds = 10.0)
            val first = Bookmark("book-1", 42.0, "Here", 1L)
            val second = Bookmark("book-2", 42.0, "There", 1L)
            val nextBookmarks = CompletableDeferred<List<Bookmark>>()
            val saved = FakeBookmarkRepository(listOf(first, second))
            val repository =
                object : BookmarkRepository by saved {
                    override fun observeBookmarks(audiobookId: String): Flow<List<Bookmark>> =
                        if (audiobookId == second.audiobookId) flow { emit(nextBookmarks.await()) } else saved.observeBookmarks(audiobookId)
                }
            val viewModel = viewModel(connection, observe, bookmarkRepository = repository)
            viewModel.uiState.test {
                assertEquals(listOf(first), awaitSatisfying { it.isLoaded }.bookmarks)
                viewModel.requestRenameBookmark(first)
                awaitSatisfying { it.bookmarkToRename == first }
                every { observe("lib-1", "book-2") } returns flowOf(null)
                (connection.playbackState as MutableStateFlow<PlaybackState>).value =
                    PlaybackState(audiobook = testAudiobook(id = "book-2"), status = PlaybackStatus.PREPARING)
                val switching = awaitSatisfying { it.playback.audiobook?.id == "book-2" }
                assertEquals(emptyList<Bookmark>(), switching.bookmarks)
                assertNull(switching.bookmarkToRename)
                viewModel.renameBookmark(first, "Not this book")
                viewModel.deleteBookmark(first)
                nextBookmarks.complete(listOf(second))
                val loaded = awaitSatisfying { it.isLoaded }
                assertEquals(listOf(second), loaded.bookmarks)
                assertNull(loaded.bookmarkToRename)
                assertEquals(listOf(first, second), saved.bookmarks.value)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `renaming closes the dialog and saves the new title`() =
        runTest {
            val (connection, observe) = playingBook(positionSeconds = 10.0)
            val mine = Bookmark("book-1", 42.0, "Here", 1L)
            val bookmarks = FakeBookmarkRepository(listOf(mine))
            val viewModel = viewModel(connection, observe, bookmarkRepository = bookmarks)
            backgroundScope.launch { viewModel.uiState.collect {} }
            advanceUntilIdle()
            viewModel.requestRenameBookmark(mine)
            advanceUntilIdle()
            assertEquals(mine, viewModel.uiState.value.bookmarkToRename)
            viewModel.renameBookmark(mine, "The duel")
            advanceUntilIdle()
            assertEquals(null, viewModel.uiState.value.bookmarkToRename)
            assertEquals(
                "The duel",
                bookmarks.bookmarks.value
                    .single()
                    .title,
            )
        }

    @Test
    fun `deleting offers Undo on the snackbar, which brings the bookmark back`() =
        runTest {
            val (connection, observe) = playingBook(positionSeconds = 10.0)
            val mine = Bookmark("book-1", 42.0, "Here", 1L)
            val bookmarks = FakeBookmarkRepository(listOf(mine))
            val snackbar = SnackbarController()
            val viewModel = viewModel(connection, observe, snackbar = snackbar, bookmarkRepository = bookmarks)
            advanceUntilIdle()
            viewModel.bookmarkMessages.test {
                viewModel.deleteBookmark(mine)
                advanceUntilIdle()
                assertEquals(emptyList<Bookmark>(), bookmarks.bookmarks.value)
                val message = awaitItem()
                assertEquals(UiText.Resource(R.string.bookmark_deleted), message.text)
                assertEquals(UiText.Resource(R.string.bookmark_undo), message.action?.label)
                message.action?.onAction?.invoke()
            }
            advanceUntilIdle()
            assertEquals(listOf(mine), bookmarks.bookmarks.value)
        }

    @Test
    fun `each playback error shown leaves a breadcrumb of the failure and whether it was starting or playing`() =
        runTest {
            ShownErrors.forgetAll()
            val connection = mockk<PlaybackConnection>()
            every { connection.playbackState } returns MutableStateFlow(PlaybackState())
            val notices = MutableSharedFlow<PlaybackNotice>()
            viewModel(connection, notices = notices)
            advanceUntilIdle()
            val logged = CapturingTree().also(Timber::plant)
            try {
                notices.emit(PlaybackNotice.CouldNotPlay(PlaybackFailure.OFFLINE))
                notices.emit(PlaybackNotice.Stopped(PlaybackFailure.SERVER))
                notices.emit(PlaybackNotice.MovedToServerProgress(120.0))
                advanceUntilIdle()
                assertEquals(
                    listOf("Showed error OFFLINE on Playback start", "Showed error SERVER on Playback"),
                    logged.entries.map { it.message },
                )
            } finally {
                Timber.uproot(logged)
            }
        }

    @Test
    fun `playback notices show in the app's snackbar`() =
        runTest {
            val connection = mockk<PlaybackConnection>()
            every { connection.playbackState } returns MutableStateFlow(PlaybackState())
            val notices = MutableSharedFlow<PlaybackNotice>()
            val snackbar = SnackbarController()
            viewModel(connection, notices = notices, snackbar = snackbar)
            advanceUntilIdle()
            notices.emit(PlaybackNotice.CouldNotPlay(PlaybackFailure.OFFLINE))
            advanceUntilIdle()
            snackbar.messages.test {
                assertEquals(
                    SnackbarMessage(UiText.Resource(R.string.player_error_offline), SnackbarType.ERROR),
                    awaitItem(),
                )
            }
        }

    @Test
    fun `playback Android held back for the want of local network access asks for it`() =
        runTest {
            val connection = mockk<PlaybackConnection>()
            every { connection.playbackState } returns MutableStateFlow(PlaybackState())
            val notices = MutableSharedFlow<PlaybackNotice>()
            val snackbar = SnackbarController()
            viewModel(connection, notices = notices, snackbar = snackbar)
            advanceUntilIdle()
            notices.emit(PlaybackNotice.CouldNotPlay(PlaybackFailure.LOCAL_NETWORK_ACCESS))
            notices.emit(PlaybackNotice.Stopped(PlaybackFailure.LOCAL_NETWORK_ACCESS))
            advanceUntilIdle()
            snackbar.messages.test {
                repeat(2) {
                    val message = awaitItem()
                    assertEquals(UiText.Resource(R.string.local_network_needed), message.text)
                    assertEquals(UiText.Resource(R.string.local_network_allow), message.action?.label)
                }
            }
        }

    @Test
    fun `a place from another device shows only while the app is on screen, and Go there takes the book back there`() =
        runTest {
            val connection = mockk<PlaybackConnection>(relaxUnitFun = true)
            val book = testAudiobook()
            every { connection.playbackState } returns MutableStateFlow(PlaybackState(audiobook = book, status = PlaybackStatus.PLAYING))
            val notices = MutableSharedFlow<PlaybackNotice>()
            val snackbar = SnackbarController()
            viewModel(connection, observe = noDetail(), notices = notices, snackbar = snackbar)
            advanceUntilIdle()
            notices.emit(PlaybackNotice.JumpedAheadToServerPlace(11_525.0))
            advanceUntilIdle()
            val onScreen = launch { snackbar.whileOnScreen { awaitCancellation() } }
            advanceUntilIdle()
            notices.emit(PlaybackNotice.ServerPlaceBehind(book.id, 9_910.0))
            advanceUntilIdle()
            onScreen.cancel()
            snackbar.messages.test {
                val message = awaitItem()
                assertEquals(UiText.Resource(R.string.player_server_place_behind, listOf("2:45:10")), message.text)
                message.action!!.onAction()
                expectNoEvents()
            }
            verify(exactly = 1) { connection.seekToBookSeconds(9_910.0, book.id) }
        }

    @Test
    fun `Go there does nothing once another book plays`() =
        runTest {
            val connection = mockk<PlaybackConnection>(relaxUnitFun = true)
            val playback = MutableStateFlow(PlaybackState(audiobook = testAudiobook(), status = PlaybackStatus.PLAYING))
            every { connection.playbackState } returns playback
            val notices = MutableSharedFlow<PlaybackNotice>()
            val snackbar = SnackbarController()
            viewModel(connection, observe = noDetail(), notices = notices, snackbar = snackbar)
            val onScreen = launch { snackbar.whileOnScreen { awaitCancellation() } }
            advanceUntilIdle()
            notices.emit(PlaybackNotice.ServerPlaceBehind("book-1", 9_910.0))
            advanceUntilIdle()
            onScreen.cancel()
            playback.value = PlaybackState(audiobook = testAudiobook(id = "book-2"), status = PlaybackStatus.PLAYING)
            snackbar.messages
                .first()
                .action!!
                .onAction()
            verify(exactly = 0) { connection.seekToBookSeconds(any(), any()) }
        }

    @Test
    fun `the last book brought back shows its chapter from the device, and asks nothing of the server until it plays`() =
        runTest {
            val (connection, observe) = bookWithTwoChapters()
            val book = connection.playbackState.value.audiobook!!
            val restored = PlaybackState(audiobook = book, status = PlaybackStatus.RESTORED, currentBookPositionSeconds = 120.0)
            val playback = MutableStateFlow(restored)
            every { connection.playbackState } returns playback
            val refresh = mockk<RefreshAudiobookDetailUseCase>()
            coEvery { refresh(any(), any()) } returns DomainResult.Success(Unit)
            val viewModel = viewModel(connection, observe, refreshAudiobookDetail = refresh)
            backgroundScope.launch { viewModel.uiState.collect {} }
            advanceUntilIdle()
            assertEquals(
                "Spice",
                viewModel.uiState.value.currentChapter
                    ?.title,
            )
            coVerify(exactly = 0) { refresh(any(), any()) }
            // play: the book loads, and what the server has of it is asked for once
            playback.value = playback.value.copy(status = PlaybackStatus.PREPARING)
            advanceUntilIdle()
            playback.value = playback.value.copy(status = PlaybackStatus.PLAYING)
            advanceUntilIdle()
            coVerify(exactly = 1) { refresh(book.libraryId, book.id) }
            assertEquals(
                "Spice",
                viewModel.uiState.value.currentChapter
                    ?.title,
            )
        }

    @Test
    fun `the book in the player is current when first read, though nothing collected it before`() =
        runTest {
            val playback = MutableStateFlow(PlaybackState())
            val connection = mockk<PlaybackConnection>(relaxUnitFun = true)
            every { connection.playbackState } returns playback
            val viewModel = viewModel(connection, noDetail())
            // the last book comes back under the splash, where the app draws nothing and collects nothing
            playback.value = PlaybackState(audiobook = testAudiobook(), status = PlaybackStatus.RESTORED)
            advanceUntilIdle()
            assertEquals(testAudiobook(), viewModel.playingAudiobook.value)
        }

    @Test
    fun `the mini player's book comes in once its chapters, bookmarks and settings are read, with nothing collecting`() =
        runTest {
            val book = testAudiobook(id = "book-1").copy(title = "Dune", durationInSeconds = 200L)
            val playback = MutableStateFlow(PlaybackState())
            val connection = mockk<PlaybackConnection>(relaxUnitFun = true)
            every { connection.playbackState } returns playback
            // the device's answer for the book's chapters, held back
            val cached = MutableSharedFlow<AudiobookDetail?>()
            val observe = mockk<ObserveAudiobookDetailUseCase>()
            every { observe(any(), any()) } returns cached
            val settings = FakeAppSettingsStore(AppSettings(skipBackwardSeconds = 10, skipForwardSeconds = 45))
            val viewModel = viewModel(connection, observe, appSettingsStore = settings)
            playback.value = PlaybackState(audiobook = book, status = PlaybackStatus.RESTORED, currentBookPositionSeconds = 120.0)
            advanceUntilIdle()
            assertNull(viewModel.playingAudiobook.value)
            assertFalse(viewModel.uiState.value.isLoaded)
            cached.emit(
                AudiobookDetail(
                    audiobook = book,
                    description = null,
                    chapters = listOf(AudiobookChapter("Arrakis", 0, 100), AudiobookChapter("Spice", 100, 200)),
                    tracks = emptyList(),
                    refreshedAtMillis = 0L,
                ),
            )
            advanceUntilIdle()
            assertEquals(book, viewModel.playingAudiobook.value)
            val state = viewModel.uiState.value
            assertTrue(state.isLoaded)
            assertEquals("Spice", state.currentChapter?.title)
            assertEquals(10, state.preferences.skipBackwardSeconds)
            assertEquals(45, state.preferences.skipForwardSeconds)
        }

    @Test
    fun `a book with nothing on the device comes in once the device has said so`() =
        runTest {
            val playback = MutableStateFlow(PlaybackState())
            val connection = mockk<PlaybackConnection>(relaxUnitFun = true)
            every { connection.playbackState } returns playback
            val viewModel = viewModel(connection, noDetail())
            playback.value = PlaybackState(audiobook = testAudiobook(), status = PlaybackStatus.PREPARING)
            advanceUntilIdle()
            assertEquals(testAudiobook(), viewModel.playingAudiobook.value)
            assertNull(
                viewModel.uiState.value.currentChapter
                    ?.title,
            )
        }

    @Test
    fun `a book taking over from the one the mini player shows comes in at once`() =
        runTest {
            val (connection, observe) = bookWithTwoChapters()
            val viewModel = viewModel(connection, observe)
            advanceUntilIdle()
            assertEquals("book-1", viewModel.playingAudiobook.value?.id)
            every { observe("lib-1", "book-2") } returns flow { awaitCancellation() }
            (connection.playbackState as MutableStateFlow<PlaybackState>).value =
                PlaybackState(audiobook = testAudiobook(id = "book-2"), status = PlaybackStatus.PREPARING)
            advanceUntilIdle()
            assertEquals("book-2", viewModel.playingAudiobook.value?.id)
            assertFalse(viewModel.uiState.value.isLoaded)
        }

    @Test
    fun `the splash hears once the book in the player can draw in full`() =
        runTest {
            val book = testAudiobook().copy(coverUrl = "")
            val playback = MutableStateFlow(PlaybackState())
            val connection = mockk<PlaybackConnection>(relaxUnitFun = true)
            every { connection.playbackState } returns playback
            val cached = MutableSharedFlow<AudiobookDetail?>()
            val observe = mockk<ObserveAudiobookDetailUseCase>()
            every { observe(any(), any()) } returns cached
            val readiness = readiness(connection)
            viewModel(connection, observe, readiness = readiness)
            playback.value = PlaybackState(audiobook = book, status = PlaybackStatus.RESTORED)
            val ready = async { readiness.awaitFirstFrame() }
            advanceUntilIdle()
            assertFalse(ready.isCompleted)
            cached.emit(null)
            advanceUntilIdle()
            assertTrue(ready.isCompleted)
        }

    @Test
    fun `arm and cancel delegate to the connection`() =
        runTest {
            val connection = mockk<PlaybackConnection>()
            every { connection.playbackState } returns MutableStateFlow(PlaybackState())
            every { connection.startSleepTimer(any()) } just Runs
            every { connection.cancelSleepTimer() } just Runs
            val viewModel = viewModel(connection)
            viewModel.armSleepTimer(15)
            viewModel.cancelSleepTimer()
            verify { connection.startSleepTimer(15) }
            verify { connection.cancelSleepTimer() }
        }

    @Test
    fun `stop delegates to the connection, which empties Now Playing`() =
        runTest {
            val connection = mockk<PlaybackConnection>()
            every { connection.playbackState } returns MutableStateFlow(PlaybackState())
            every { connection.stopPlayback() } just Runs
            val viewModel = viewModel(connection)
            viewModel.stopPlayback()
            verify(exactly = 1) { connection.stopPlayback() }
        }

    @Test
    fun `arm end of chapter resolves the live chapter end`() =
        runTest {
            val book =
                Audiobook(
                    id = "book-1",
                    libraryId = "lib-1",
                    title = "The Book",
                    author = "Author",
                    coverUrl = "",
                    series = null,
                    durationInSeconds = 300,
                )
            val chapters =
                listOf(
                    AudiobookChapter(title = "A", startInSeconds = 0, endInSeconds = 100),
                    AudiobookChapter(title = "B", startInSeconds = 100, endInSeconds = 200),
                )
            val playback = MutableStateFlow(PlaybackState(audiobook = book, currentBookPositionSeconds = 50.0))
            val connection = mockk<PlaybackConnection>()
            every { connection.playbackState } returns playback
            every { connection.startSleepAtChapterEnd(any()) } just Runs
            val observe = mockk<ObserveAudiobookDetailUseCase>()
            every { observe(any(), any()) } returns
                flowOf(
                    AudiobookDetail(
                        audiobook = book,
                        description = null,
                        chapters = chapters,
                        tracks = emptyList(),
                        refreshedAtMillis = 0L,
                    ),
                )
            val viewModel = viewModel(connection, observe)
            advanceUntilIdle()
            viewModel.armSleepEndOfChapter()
            verify { connection.startSleepAtChapterEnd(100.0) }
        }

    @Test
    fun `the sleep duration is the persisted pick before anything shows it`() =
        runTest {
            val connection = mockk<PlaybackConnection>()
            every { connection.playbackState } returns MutableStateFlow(PlaybackState())
            val viewModel =
                viewModel(
                    connection,
                    appSettingsStore = FakeAppSettingsStore(AppSettings(sleepTimerMinutes = 45)),
                )
            advanceUntilIdle()
            // the sleep sheet's first frame reads it as it opens
            assertEquals(45, viewModel.sleepTimerMinutes.value)
        }

    @Test
    fun `saving sleep duration persists without arming`() =
        runTest {
            val connection = mockk<PlaybackConnection>()
            every { connection.playbackState } returns MutableStateFlow(PlaybackState())
            val store = FakeAppSettingsStore()
            val viewModel = viewModel(connection, appSettingsStore = store)
            viewModel.saveSleepTimerMinutes(60)
            advanceUntilIdle()
            assertEquals(60, store.settings.first().sleepTimerMinutes)
            verify(exactly = 0) { connection.startSleepTimer(any()) }
        }

    @Test
    fun `arm end of chapter is a no-op without a boundary`() =
        runTest {
            val book =
                Audiobook(
                    id = "book-1",
                    libraryId = "lib-1",
                    title = "The Book",
                    author = "Author",
                    coverUrl = "",
                    series = null,
                    durationInSeconds = null,
                )
            val playback = MutableStateFlow(PlaybackState(audiobook = book, currentBookPositionSeconds = 50.0))
            val connection = mockk<PlaybackConnection>()
            every { connection.playbackState } returns playback
            val observe = mockk<ObserveAudiobookDetailUseCase>()
            every { observe(any(), any()) } returns
                flowOf(
                    AudiobookDetail(
                        audiobook = book,
                        description = null,
                        chapters = emptyList(),
                        tracks = emptyList(),
                        refreshedAtMillis = 0L,
                    ),
                )
            val viewModel = viewModel(connection, observe)
            advanceUntilIdle()
            viewModel.armSleepEndOfChapter()
            verify(exactly = 0) { connection.startSleepAtChapterEnd(any()) }
        }

    private fun noDetail() = mockk<ObserveAudiobookDetailUseCase>().also { every { it(any(), any()) } returns flowOf(null) }

    private fun viewModel(
        connection: PlaybackConnection,
        observe: ObserveAudiobookDetailUseCase = mockk(),
        appSettingsStore: AppSettingsStore = FakeAppSettingsStore(),
        notices: Flow<PlaybackNotice> = emptyFlow(),
        snackbar: SnackbarController = SnackbarController(),
        bookmarkRepository: BookmarkRepository = FakeBookmarkRepository(),
        downloads: List<TrackDownload> = emptyList(),
        getValidSession: GetValidSessionUseCase = mockk<GetValidSessionUseCase>().also { coEvery { it() } returns null },
        refreshAudiobookDetail: RefreshAudiobookDetailUseCase = signedOutRefresh(),
        readiness: NowPlayingReadiness = readiness(connection),
        sessions: SessionStore = FakeSessionStore(SESSION),
    ): NowPlayingViewModel {
        every { connection.notices } returns notices
        val scheduler = FakeBookmarkSyncScheduler()
        return NowPlayingViewModel(
            playbackConnection = connection,
            observeAudiobookDetail = observe,
            refreshAudiobookDetail = refreshAudiobookDetail,
            appSettingsStore = appSettingsStore,
            snackbar = snackbar,
            bookmarks =
                BookmarkInteractions(
                    observe = ObserveBookmarksUseCase(bookmarkRepository),
                    add = AddBookmarkUseCase(bookmarkRepository, scheduler, WallClock { NOW_MILLIS }, EnglishNames),
                    rename = RenameBookmarkUseCase(bookmarkRepository, scheduler),
                    delete = DeleteBookmarkUseCase(bookmarkRepository, scheduler),
                    restore = RestoreBookmarkUseCase(bookmarkRepository, scheduler),
                    refresh =
                        RefreshBookmarksUseCase(
                            SyncBookmarksUseCase(bookmarkRepository, getValidSession),
                            SchedulePendingBookmarkSyncUseCase(bookmarkRepository, scheduler),
                            GetCurrentSessionUseCase(FakeSessionStore(null)),
                        ),
                ),
            chapterDownloads = chapterDownloads(downloads),
            readiness = readiness,
            localNetworkPrompt = LocalNetworkPrompt(snackbar, FakeLocalNetworkAccess()),
            appScope = CoroutineScope(SupervisorJob() + dispatcher),
            mainDispatcher = dispatcher,
            observeSession = ObserveSessionUseCase(sessions),
            positionCalculator = PlaybackPositionCalculator(),
        )
    }

    private fun signedOutRefresh() =
        mockk<RefreshAudiobookDetailUseCase>().also { coEvery { it(any(), any()) } returns DomainResult.Failure(CatalogError.AUTH) }

    /** With the cover theme off, so nothing here needs the device's images. */
    private fun readiness(connection: PlaybackConnection) =
        NowPlayingReadiness(connection, FakeAppSettingsStore(AppSettings(useCoverTheme = false)), mockk(), dispatcher)

    private val downloadChapter = mockk<DownloadChapterUseCase>()
    private val cancelChapterDownload = mockk<CancelChapterDownloadUseCase>()
    private val deleteChapterDownload = mockk<DeleteChapterDownloadUseCase>()

    private fun chapterDownloads(downloads: List<TrackDownload>): ChapterDownloads {
        val observeDownloads = mockk<ObserveBookDownloadsUseCase>()
        every { observeDownloads(any()) } returns flowOf(downloads)
        coEvery { downloadChapter(any(), any(), any()) } returns DownloadChapterResult.Enqueued(1)
        coEvery { cancelChapterDownload(any(), any(), any()) } returns CancelChapterDownloadResult.Cancelled(1)
        coEvery { deleteChapterDownload(any(), any(), any(), any()) } returns DeleteChapterDownloadResult.Deleted(1)
        return ChapterDownloads(observeDownloads, downloadChapter, cancelChapterDownload, deleteChapterDownload, DownloadScopeCalculator())
    }

    /** A book playing at its start, whose detail has two chapters, each its own track. */
    private fun bookWithTwoChapters(): Pair<PlaybackConnection, ObserveAudiobookDetailUseCase> {
        val book = testAudiobook(id = "book-1").copy(title = "Dune", durationInSeconds = 200L)
        val connection = mockk<PlaybackConnection>(relaxUnitFun = true)
        every { connection.playbackState } returns MutableStateFlow(PlaybackState(audiobook = book, currentBookPositionSeconds = 10.0))
        val observe = mockk<ObserveAudiobookDetailUseCase>()
        every { observe(any(), any()) } returns
            flowOf(
                AudiobookDetail(
                    audiobook = book,
                    description = null,
                    chapters = listOf(AudiobookChapter("Arrakis", 0, 100), AudiobookChapter("Spice", 100, 200)),
                    tracks =
                        listOf(
                            AudiobookTrack(0, 0, 100, "Track 0", "https://example.com/0.mp3", "audio/mpeg"),
                            AudiobookTrack(1, 100, 100, "Track 1", "https://example.com/1.mp3", "audio/mpeg"),
                        ),
                    refreshedAtMillis = 0L,
                ),
            )
        return connection to observe
    }

    private fun completed(trackIndex: Int) =
        TrackDownload(
            audiobookId = "book-1",
            trackIndex = trackIndex,
            status = DownloadStatus.COMPLETED,
            bytesDownloaded = 500L,
            totalBytes = 500L,
            localPath = null,
        )

    /** A book playing at [positionSeconds], whose detail has one chapter covering its start. */
    private fun playingBook(
        positionSeconds: Double,
        chapters: List<AudiobookChapter> = listOf(AudiobookChapter("Chapter 1", startInSeconds = 0, endInSeconds = 600)),
    ): Pair<PlaybackConnection, ObserveAudiobookDetailUseCase> {
        val book = testAudiobook(id = "book-1").copy(title = "Dune")
        val connection = mockk<PlaybackConnection>(relaxUnitFun = true)
        every { connection.playbackState } returns
            MutableStateFlow(PlaybackState(audiobook = book, currentBookPositionSeconds = positionSeconds))
        val observe = mockk<ObserveAudiobookDetailUseCase>()
        every { observe(any(), any()) } returns
            flowOf(
                AudiobookDetail(
                    audiobook = book,
                    description = null,
                    chapters = chapters,
                    tracks = emptyList(),
                    refreshedAtMillis = 0L,
                ),
            )
        return connection to observe
    }

    @Test
    fun `the chapters sheet shows each chapter's download for the playing book`() =
        runTest {
            val (connection, observe) = bookWithTwoChapters()
            val viewModel = viewModel(connection, observe, downloads = listOf(completed(1)))
            viewModel.uiState.test {
                val loaded = awaitSatisfying { it.chapterDownloads.size == 2 }
                assertEquals(
                    listOf(DownloadButtonStatus.NOT_DOWNLOADED, DownloadButtonStatus.DOWNLOADED),
                    loaded.chapterDownloads.map { it.status },
                )
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `a chapter's download button downloads and cancels, and deletes once confirmed`() =
        runTest {
            val (connection, observe) = bookWithTwoChapters()
            val viewModel = viewModel(connection, observe, downloads = listOf(completed(1)))
            viewModel.uiState.test {
                awaitSatisfying { it.chapterDownloads.size == 2 }
                viewModel.onChapterDownload("book-1", ChapterDownloadAction.Download(0))
                advanceUntilIdle()
                viewModel.onChapterDownload("book-1", ChapterDownloadAction.Cancel(0))
                advanceUntilIdle()
                coVerify { downloadChapter("lib-1", "book-1", 0) }
                coVerify { cancelChapterDownload("lib-1", "book-1", 0) }
                viewModel.onChapterDownload("book-1", ChapterDownloadAction.Delete(1))
                assertEquals(
                    DeleteDownloadTarget.Chapter(1, "Spice", 500L),
                    awaitSatisfying { it.pendingChapterDelete != null }.pendingChapterDelete,
                )
                coVerify(exactly = 0) { deleteChapterDownload(any(), any(), any(), any()) }
                viewModel.confirmChapterDelete()
                awaitSatisfying { it.pendingChapterDelete == null }
                advanceUntilIdle()
                coVerify { deleteChapterDownload("lib-1", "book-1", 1, SESSION.signInKey) }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `a chapter delete confirmed as another book loads deletes the chapter of the book it was asked for`() =
        runTest {
            val (connection, observe) = bookWithTwoChapters()
            val viewModel = viewModel(connection, observe, downloads = listOf(completed(1)))
            viewModel.uiState.test {
                awaitSatisfying { it.chapterDownloads.size == 2 }
                viewModel.onChapterDownload("book-1", ChapterDownloadAction.Delete(1))
                awaitSatisfying { it.pendingChapterDelete != null }
                (connection.playbackState as MutableStateFlow<PlaybackState>).value =
                    PlaybackState(audiobook = testAudiobook(id = "book-2"), status = PlaybackStatus.PREPARING)
                viewModel.confirmChapterDelete()
                advanceUntilIdle()
                coVerify { deleteChapterDownload("lib-1", "book-1", 1, SESSION.signInKey) }
                coVerify(exactly = 0) { deleteChapterDownload(any(), "book-2", any(), any()) }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `two taps on a chapter delete's confirm delete once, and the dialog shows the delete until it's done`() =
        runTest {
            val deleted = CompletableDeferred<Unit>()
            val (connection, observe) = bookWithTwoChapters()
            val viewModel = viewModel(connection, observe, downloads = listOf(completed(1)))
            coEvery { deleteChapterDownload(any(), any(), any(), any()) } coAnswers {
                deleted.await()
                DeleteChapterDownloadResult.Deleted(1)
            }
            viewModel.uiState.test {
                awaitSatisfying { it.chapterDownloads.size == 2 }
                viewModel.onChapterDownload("book-1", ChapterDownloadAction.Delete(1))
                awaitSatisfying { it.pendingChapterDelete != null }
                viewModel.confirmChapterDelete()
                viewModel.confirmChapterDelete()
                assertEquals(
                    DeleteDownloadTarget.Chapter(1, "Spice", 500L),
                    awaitSatisfying { it.isDeletingChapter }.pendingChapterDelete,
                )
                deleted.complete(Unit)
                awaitSatisfying { it.pendingChapterDelete == null && !it.isDeletingChapter }
                coVerify(exactly = 1) { deleteChapterDownload("lib-1", "book-1", 1, SESSION.signInKey) }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `a confirmed chapter delete finishes after the player view model is cleared`() =
        runTest {
            val started = CompletableDeferred<Unit>()
            val finish = CompletableDeferred<Unit>()
            val deleted = CompletableDeferred<Unit>()
            val (connection, observe) = bookWithTwoChapters()
            val viewModel = viewModel(connection, observe, downloads = listOf(completed(1)))
            val store = ViewModelStore().apply { put("player", viewModel) }
            coEvery { deleteChapterDownload("lib-1", "book-1", 1, SESSION.signInKey) } coAnswers {
                started.complete(Unit)
                finish.await()
                deleted.complete(Unit)
                DeleteChapterDownloadResult.Deleted(1)
            }
            advanceUntilIdle()
            viewModel.onChapterDownload("book-1", ChapterDownloadAction.Delete(1))
            viewModel.confirmChapterDelete()
            started.await()
            store.clear()
            finish.complete(Unit)
            advanceUntilIdle()
            assertTrue(deleted.isCompleted)
        }

    @Test
    fun `a chapter delete asked for before another sign-in cannot delete its downloads`() =
        runTest {
            val sessions = FakeSessionStore(SESSION)
            val (connection, observe) = bookWithTwoChapters()
            val catalog = FakeAudiobookRepository().apply { setDetail("lib-1", "book-1", observe("lib-1", "book-1").first()) }
            val downloads = FakeDownloadRepository(sessions)
            val viewModel = viewModel(connection, observe, downloads = listOf(completed(1)), sessions = sessions)
            coEvery { deleteChapterDownload(any(), any(), any(), any()) } coAnswers {
                DeleteChapterDownloadUseCase(catalog, downloads, DownloadScopeCalculator())(arg(0), arg(1), arg(2), arg(3))
            }
            advanceUntilIdle()
            viewModel.onChapterDownload("book-1", ChapterDownloadAction.Delete(1))
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.pendingChapterDelete != null)
            sessions.saveSession(SESSION.copy(signInId = "sign-in-2"))
            viewModel.confirmChapterDelete()
            advanceUntilIdle()
            assertEquals(emptyList<Pair<String, Int>>(), downloads.deletedTracks)
            assertNull(viewModel.uiState.value.pendingChapterDelete)
            viewModel.onChapterDownload("book-1", ChapterDownloadAction.Delete(1))
            viewModel.confirmChapterDelete()
            advanceUntilIdle()
            assertEquals(listOf("book-1" to 1), downloads.deletedTracks)
        }

    @Test
    fun `a chapter delete that fails closes its dialog and says so where the chapters are`() =
        runTest {
            val (connection, observe) = bookWithTwoChapters()
            val viewModel = viewModel(connection, observe, downloads = listOf(completed(1)))
            coEvery { deleteChapterDownload(any(), any(), any(), any()) } throws IllegalStateException("database or disk is full")
            advanceUntilIdle()
            viewModel.onChapterDownload("book-1", ChapterDownloadAction.Delete(1))
            viewModel.confirmChapterDelete()
            advanceUntilIdle()
            assertNull(viewModel.uiState.value.pendingChapterDelete)
            viewModel.chapterDownloadMessages.test {
                assertEquals(UiText.Plural(R.plurals.downloads_delete_failed, 1), awaitItem().text)
            }
        }

    @Test
    fun `a tap on the Cancel a chapter's Download just turned into does nothing`() =
        runTest {
            val (connection, observe) = bookWithTwoChapters()
            val viewModel = viewModel(connection, observe)
            viewModel.uiState.test {
                awaitSatisfying { it.chapterDownloads.size == 2 }
                viewModel.onChapterDownload("book-1", ChapterDownloadAction.Download(0))
                advanceTimeBy(100L)
                viewModel.onChapterDownload("book-1", ChapterDownloadAction.Cancel(0))
                advanceUntilIdle()
                coVerify(exactly = 1) { downloadChapter("lib-1", "book-1", 0) }
                coVerify(exactly = 0) { cancelChapterDownload(any(), any(), any()) }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `a second Add bookmark tap just after the first adds nothing, though playback moved on a second`() =
        runTest {
            val (connection, observe) = playingBook(positionSeconds = 252.6)
            val bookmarks = FakeBookmarkRepository()
            val viewModel = viewModel(connection, observe, bookmarkRepository = bookmarks)
            backgroundScope.launch { viewModel.uiState.collect {} }
            advanceUntilIdle()
            viewModel.addBookmark()
            advanceTimeBy(100L)
            (connection.playbackState as MutableStateFlow<PlaybackState>).update { it.copy(currentBookPositionSeconds = 253.4) }
            viewModel.addBookmark()
            advanceUntilIdle()
            assertEquals(listOf(252.0), bookmarks.bookmarks.value.map { it.timeSeconds })
        }

    @Test
    fun `dismissing the delete question deletes nothing`() =
        runTest {
            val (connection, observe) = bookWithTwoChapters()
            val viewModel = viewModel(connection, observe, downloads = listOf(completed(1)))
            viewModel.uiState.test {
                awaitSatisfying { it.chapterDownloads.size == 2 }
                viewModel.onChapterDownload("book-1", ChapterDownloadAction.Delete(1))
                awaitSatisfying { it.pendingChapterDelete != null }
                viewModel.dismissChapterDelete()
                awaitSatisfying { it.pendingChapterDelete == null }
                coVerify(exactly = 0) { deleteChapterDownload(any(), any(), any(), any()) }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `picking a chapter asks first, and goes there once confirmed`() =
        runTest {
            val chapter = AudiobookChapter("Spice", 250, 500)
            val chapters = listOf(AudiobookChapter("Arrakis", 0, 250), chapter)
            val (connection, observe) = playingBook(positionSeconds = 10.0, chapters)
            val viewModel = viewModel(connection, observe)
            backgroundScope.launch { viewModel.uiState.collect {} }
            advanceUntilIdle()
            viewModel.playChapter("book-1", chapter)
            advanceUntilIdle()
            assertEquals(PlayFrom.Chapter("book-1", chapter, index = 1), viewModel.uiState.value.pendingPlayFrom)
            verify(exactly = 0) { connection.seekToBookSeconds(any(), any()) }
            viewModel.dismissPlayFrom()
            advanceUntilIdle()
            assertNull(viewModel.uiState.value.pendingPlayFrom)
            verify(exactly = 0) { connection.seekToBookSeconds(any(), any()) }
            viewModel.playChapter("book-1", chapter)
            viewModel.confirmPlayFrom()
            advanceUntilIdle()
            verify(exactly = 1) { connection.seekToBookSeconds(250.0, "book-1") }
        }

    @Test
    fun `a chapter question still open when another book loads is dropped, and confirming it goes nowhere`() =
        runTest {
            val (connection, observe) = playingBook(positionSeconds = 10.0)
            val viewModel = viewModel(connection, observe)
            backgroundScope.launch { viewModel.uiState.collect {} }
            advanceUntilIdle()
            viewModel.playChapter("book-1", AudiobookChapter("Spice", 250, 500))
            advanceUntilIdle()
            assertEquals(
                "book-1",
                viewModel.uiState.value.pendingPlayFrom
                    ?.audiobookId,
            )
            (connection.playbackState as MutableStateFlow<PlaybackState>).value =
                PlaybackState(audiobook = testAudiobook(id = "book-2"), status = PlaybackStatus.PREPARING)
            advanceUntilIdle()
            assertNull(viewModel.uiState.value.pendingPlayFrom)
            viewModel.confirmPlayFrom()
            advanceUntilIdle()
            verify(exactly = 0) { connection.seekToBookSeconds(any(), any()) }
        }

    @Test
    fun `a chapter confirmed just as another book shows doesn't move that book`() =
        runTest {
            val (connection, observe) = playingBook(positionSeconds = 10.0)
            val viewModel = viewModel(connection, observe)
            backgroundScope.launch { viewModel.uiState.collect {} }
            advanceUntilIdle()
            viewModel.playChapter("book-1", AudiobookChapter("Spice", 250, 500))
            advanceUntilIdle()
            // the next book shows, and the listener confirms before the question is taken down
            (connection.playbackState as MutableStateFlow<PlaybackState>).value =
                PlaybackState(audiobook = testAudiobook(id = "book-2"), status = PlaybackStatus.PREPARING)
            viewModel.confirmPlayFrom()
            advanceUntilIdle()
            verify(exactly = 0) { connection.seekToBookSeconds(any(), any()) }
        }

    @Test
    fun `a chapter picked from the last book's sheet once another plays asks nothing and goes nowhere`() =
        runTest {
            val (connection, observe) = playingBook(positionSeconds = 10.0)
            val viewModel = viewModel(connection, observe)
            backgroundScope.launch { viewModel.uiState.collect {} }
            advanceUntilIdle()
            (connection.playbackState as MutableStateFlow<PlaybackState>).value =
                PlaybackState(audiobook = testAudiobook(id = "book-2"), currentBookPositionSeconds = 10.0)
            advanceUntilIdle()
            viewModel.playChapter("book-1", AudiobookChapter("Spice", 250, 500))
            advanceUntilIdle()
            assertNull(viewModel.uiState.value.pendingPlayFrom)
            verify(exactly = 0) { connection.seekToBookSeconds(any(), any()) }
        }

    @Test
    fun `at the very start of a book there's no place to lose, so it goes straight there`() =
        runTest {
            val (connection, observe) = playingBook(positionSeconds = 0.0)
            val viewModel = viewModel(connection, observe)
            backgroundScope.launch { viewModel.uiState.collect {} }
            advanceUntilIdle()
            viewModel.playChapter("book-1", AudiobookChapter("Spice", 250, 500))
            advanceUntilIdle()
            assertNull(viewModel.uiState.value.pendingPlayFrom)
            verify(exactly = 1) { connection.seekToBookSeconds(250.0, "book-1") }
        }

    private suspend fun ReceiveTurbine<NowPlayingUiState>.awaitSatisfying(predicate: (NowPlayingUiState) -> Boolean): NowPlayingUiState {
        while (true) {
            val item = awaitItem()
            if (predicate(item)) return item
        }
    }

    private companion object {
        const val NOW_MILLIS = 1_700_000_000_000L
        val SESSION = LoginSession("access", "refresh", "user-1", "demo", "https://example.com", signInId = "sign-in-1")
    }
}
