package org.evoionosp.abstrak.presentation.bookdetails
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookDetail
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookTrack
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.usecase.FetchPlaybackProgressUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveAudiobookDetailUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveContinueListeningUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.ProgressSaveResult
import org.evoionosp.abstrak.domain.audiobook.usecase.RefreshAudiobookDetailUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.SetBookPositionUseCase
import org.evoionosp.abstrak.domain.bookmark.model.Bookmark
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
import org.evoionosp.abstrak.domain.download.usecase.CancelBookDownloadUseCase
import org.evoionosp.abstrak.domain.download.usecase.CancelChapterDownloadResult
import org.evoionosp.abstrak.domain.download.usecase.CancelChapterDownloadUseCase
import org.evoionosp.abstrak.domain.download.usecase.DeleteBookDownloadUseCase
import org.evoionosp.abstrak.domain.download.usecase.DeleteChapterDownloadResult
import org.evoionosp.abstrak.domain.download.usecase.DeleteChapterDownloadUseCase
import org.evoionosp.abstrak.domain.download.usecase.DownloadBookResult
import org.evoionosp.abstrak.domain.download.usecase.DownloadBookUseCase
import org.evoionosp.abstrak.domain.download.usecase.DownloadChapterResult
import org.evoionosp.abstrak.domain.download.usecase.DownloadChapterUseCase
import org.evoionosp.abstrak.domain.download.usecase.ObserveBookDownloadsUseCase
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.usecase.GetCurrentSessionUseCase
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.testing.FakeBookmarkRepository
import org.evoionosp.abstrak.domain.testing.FakeBookmarkSyncScheduler
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.domain.time.WallClock
import org.evoionosp.abstrak.playback.PlaybackConnection
import org.evoionosp.abstrak.playback.PlaybackState
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.navigation.BOOK_DETAILS_ARG_AUDIOBOOK_ID
import org.evoionosp.abstrak.presentation.navigation.BOOK_DETAILS_ARG_LIBRARY_ID
import org.evoionosp.abstrak.presentation.ui.book.BookPlaceEditor
import org.evoionosp.abstrak.presentation.ui.book.PlayFrom
import org.evoionosp.abstrak.presentation.ui.bookmark.BookmarkInteractions
import org.evoionosp.abstrak.presentation.ui.download.ChapterDownloadAction
import org.evoionosp.abstrak.presentation.ui.download.ChapterDownloads
import org.evoionosp.abstrak.presentation.ui.download.DeleteDownloadTarget
import org.evoionosp.abstrak.presentation.ui.download.DownloadButtonStatus
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.evoionosp.abstrak.presentation.ui.message.UiText
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BookDetailsViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val book =
        Audiobook(
            id = "book-1",
            libraryId = "lib-1",
            title = "Dune",
            author = "Frank Herbert",
            coverUrl = "https://example.com/cover.jpg",
            series = null,
            durationInSeconds = 300L,
        )
    private val chapters =
        listOf(
            AudiobookChapter(title = "Ch 1", startInSeconds = 0, endInSeconds = 100),
            AudiobookChapter(title = "Ch 2", startInSeconds = 100, endInSeconds = 200),
            AudiobookChapter(title = "Ch 3", startInSeconds = 200, endInSeconds = 300),
        )
    private val tracks =
        listOf(
            AudiobookTrack(0, 0, 60, "Track 0", "https://example.com/0.mp3", "audio/mpeg"),
            AudiobookTrack(1, 60, 60, "Track 1", "https://example.com/1.mp3", "audio/mpeg"),
            AudiobookTrack(2, 120, 60, "Track 2", "https://example.com/2.mp3", "audio/mpeg"),
            AudiobookTrack(3, 180, 60, "Track 3", "https://example.com/3.mp3", "audio/mpeg"),
            AudiobookTrack(4, 240, 60, "Track 4", "https://example.com/4.mp3", "audio/mpeg"),
        )

    /** The app's scope: it outlives the view model, as the real one does. */
    private val appScope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher(dispatcher.scheduler))

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class Harness(
        val viewModel: BookDetailsViewModel,
        val playbackConnection: PlaybackConnection,
        val downloadBook: DownloadBookUseCase,
        val downloadChapter: DownloadChapterUseCase,
        val cancelBookDownload: CancelBookDownloadUseCase,
        val cancelChapterDownload: CancelChapterDownloadUseCase,
        val deleteBookDownload: DeleteBookDownloadUseCase,
        val deleteChapterDownload: DeleteChapterDownloadUseCase,
        val setBookPosition: SetBookPositionUseCase,
        val snackbar: SnackbarController,
        val bookmarks: FakeBookmarkRepository,
    )

    private fun download(
        trackIndex: Int,
        status: DownloadStatus,
        bytesDownloaded: Long = 0L,
        totalBytes: Long? = null,
    ) = TrackDownload(
        audiobookId = "book-1",
        trackIndex = trackIndex,
        status = status,
        bytesDownloaded = bytesDownloaded,
        totalBytes = totalBytes,
        localPath = null,
    )

    private fun createHarness(
        downloads: List<TrackDownload> = emptyList(),
        playback: PlaybackState = PlaybackState(),
        session: LoginSession? = null,
        refreshAudiobookDetail: RefreshAudiobookDetailUseCase = mockk(),
        cachedShelf: List<Audiobook> = emptyList(),
        serverProgress: PlaybackProgress? = null,
        detail: AudiobookDetail? = null,
        bookmarks: FakeBookmarkRepository = FakeBookmarkRepository(),
        fetchProgress: FetchPlaybackProgressUseCase? = null,
        setBookPosition: SetBookPositionUseCase? = null,
        cached: Boolean = true,
        signedInWhenAsked: LoginSession? = this.session.copy(signInId = SIGN_IN),
    ): Harness {
        val playbackConnection = mockk<PlaybackConnection>(relaxUnitFun = true)
        val playbackState = MutableStateFlow(playback)
        every { playbackConnection.playbackState } returns playbackState
        every { playbackConnection.stopWithoutSaving() } answers { playbackState.value = PlaybackState() }
        val observeAudiobookDetail = mockk<ObserveAudiobookDetailUseCase>()
        every { observeAudiobookDetail(any(), any()) } returns
            if (!cached) {
                flowOf(null)
            } else {
                flowOf(
                    detail ?: AudiobookDetail(
                        audiobook = book,
                        description = null,
                        chapters = chapters,
                        tracks = tracks,
                        refreshedAtMillis = 0L,
                    ),
                )
            }
        val observeContinueListening = mockk<ObserveContinueListeningUseCase>()
        every { observeContinueListening("lib-1") } returns flowOf(cachedShelf)
        val fetchPlaybackProgress =
            fetchProgress ?: mockk<FetchPlaybackProgressUseCase>().also {
                coEvery { it(any(), any(), any()) } returns serverProgress
            }
        val getValidSession = mockk<GetValidSessionUseCase>()
        coEvery { getValidSession() } returns session
        val observeBookDownloads = mockk<ObserveBookDownloadsUseCase>()
        every { observeBookDownloads(any()) } returns flowOf(downloads)
        val downloadBook = mockk<DownloadBookUseCase>()
        coEvery { downloadBook(any(), any(), any(), any(), any()) } returns DownloadBookResult.Enqueued(1)
        val downloadChapter = mockk<DownloadChapterUseCase>()
        coEvery { downloadChapter(any(), any(), any(), any()) } returns DownloadChapterResult.Enqueued(1)
        val cancelBookDownload = mockk<CancelBookDownloadUseCase>()
        coEvery { cancelBookDownload(any()) } returns Unit
        val cancelChapterDownload = mockk<CancelChapterDownloadUseCase>()
        coEvery { cancelChapterDownload(any(), any(), any()) } returns CancelChapterDownloadResult.Cancelled(1)
        val deleteBookDownload = mockk<DeleteBookDownloadUseCase>()
        coEvery { deleteBookDownload(any()) } returns Unit
        val deleteChapterDownload = mockk<DeleteChapterDownloadUseCase>()
        coEvery { deleteChapterDownload(any(), any(), any()) } returns DeleteChapterDownloadResult.Deleted(1)
        val setBookPosition =
            setBookPosition ?: mockk<SetBookPositionUseCase>().also {
                coEvery { it(any(), any(), any(), any(), any(), any(), any()) } returns ProgressSaveResult.SAVED
            }
        val snackbar = SnackbarController()
        val scheduler = FakeBookmarkSyncScheduler()
        val viewModel =
            BookDetailsViewModel(
                savedStateHandle =
                    SavedStateHandle(
                        mapOf(
                            BOOK_DETAILS_ARG_LIBRARY_ID to "lib-1",
                            BOOK_DETAILS_ARG_AUDIOBOOK_ID to "book-1",
                        ),
                    ),
                playbackConnection = playbackConnection,
                observeAudiobookDetail = observeAudiobookDetail,
                refreshAudiobookDetail = refreshAudiobookDetail,
                fetchPlaybackProgress = fetchPlaybackProgress,
                observeContinueListening = observeContinueListening,
                getValidSessionUseCase = getValidSession,
                chapterDownloads =
                    ChapterDownloads(
                        observeBookDownloads = observeBookDownloads,
                        downloadChapter = downloadChapter,
                        cancelChapterDownload = cancelChapterDownload,
                        deleteChapterDownload = deleteChapterDownload,
                        scopeCalculator = DownloadScopeCalculator(),
                    ),
                downloadBook = downloadBook,
                cancelBookDownload = cancelBookDownload,
                deleteBookDownload = deleteBookDownload,
                scopeCalculator = DownloadScopeCalculator(),
                placeEditor =
                    BookPlaceEditor(
                        playbackConnection,
                        setBookPosition,
                        mockk<GetCurrentSessionUseCase> { coEvery { this@mockk.invoke() } returns signedInWhenAsked },
                        appScope,
                        dispatcher,
                    ),
                appScope = appScope,
                bookmarkInteractions =
                    BookmarkInteractions(
                        observe = ObserveBookmarksUseCase(bookmarks),
                        add = AddBookmarkUseCase(bookmarks, scheduler, WallClock { 1L }),
                        rename = RenameBookmarkUseCase(bookmarks, scheduler),
                        delete = DeleteBookmarkUseCase(bookmarks, scheduler),
                        restore = RestoreBookmarkUseCase(bookmarks, scheduler),
                        refresh =
                            RefreshBookmarksUseCase(
                                SyncBookmarksUseCase(bookmarks, getValidSession),
                                SchedulePendingBookmarkSyncUseCase(bookmarks, scheduler),
                                GetCurrentSessionUseCase(FakeSessionStore(null)),
                            ),
                    ),
                snackbar = snackbar,
                clock = WallClock { NOW_MILLIS },
            )
        return Harness(
            viewModel = viewModel,
            playbackConnection = playbackConnection,
            downloadBook = downloadBook,
            downloadChapter = downloadChapter,
            cancelBookDownload = cancelBookDownload,
            cancelChapterDownload = cancelChapterDownload,
            deleteBookDownload = deleteBookDownload,
            deleteChapterDownload = deleteChapterDownload,
            setBookPosition = setBookPosition,
            snackbar = snackbar,
            bookmarks = bookmarks,
        )
    }

    private suspend fun ReceiveTurbine<BookDetailsUiState>.awaitSatisfying(
        predicate: (BookDetailsUiState) -> Boolean,
    ): BookDetailsUiState {
        var item = awaitItem()
        while (!predicate(item)) item = awaitItem()
        return item
    }

    @Test
    fun `shows the cached book while the refresh is still running`() =
        runTest {
            val refresh = mockk<RefreshAudiobookDetailUseCase>()
            coEvery { refresh(any(), any(), any(), any()) } coAnswers { awaitCancellation() }
            val harness =
                createHarness(
                    session =
                        LoginSession(
                            accessToken = "token",
                            refreshToken = null,
                            userId = null,
                            username = "reader",
                            baseUrl = "https://abs.example.com",
                        ),
                    refreshAudiobookDetail = refresh,
                )
            harness.viewModel.uiState.test {
                val state = awaitSatisfying { it.audiobook != null }
                assertEquals(book, state.audiobook)
                assertEquals(chapters, state.chapters)
                cancelAndIgnoreRemainingEvents()
            }
            coVerify { refresh(any(), any(), "lib-1", "book-1") }
        }

    @Test
    fun `a book never listened to has nothing to continue`() =
        runTest {
            val harness = createHarness()
            harness.viewModel.uiState.test {
                assertFalse(awaitSatisfying { it.audiobook != null }.hasProgress)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `the shelf's cached position counts before the server answers or offline`() =
        runTest {
            val harness = createHarness(cachedShelf = listOf(book.copy(progressSeconds = 150.0)))
            harness.viewModel.uiState.test {
                assertTrue(awaitSatisfying { it.progressSeconds == 150.0 }.hasProgress)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `the server's position wins over the cached one`() =
        runTest {
            val harness =
                createHarness(
                    session = session,
                    refreshAudiobookDetail = succeedingRefresh(),
                    cachedShelf = listOf(book.copy(progressSeconds = 150.0)),
                    serverProgress = PlaybackProgress(currentTimeSeconds = 120.0, durationSeconds = 300.0, isFinished = false),
                )
            harness.viewModel.uiState.test {
                assertTrue(awaitSatisfying { it.progressSeconds == 120.0 }.hasProgress)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `a finished book has nothing to continue even when the shelf cached it`() =
        runTest {
            val harness =
                createHarness(
                    session = session,
                    refreshAudiobookDetail = succeedingRefresh(),
                    cachedShelf = listOf(book.copy(progressSeconds = 150.0)),
                    serverProgress = PlaybackProgress(currentTimeSeconds = 300.0, durationSeconds = 300.0, isFinished = true),
                )
            harness.viewModel.uiState.test {
                val state = awaitSatisfying { it.audiobook != null }
                assertEquals(0.0, state.progressSeconds, 0.0)
                assertFalse(state.hasProgress)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `the playing book continues from its live position`() =
        runTest {
            val harness = createHarness(playback = PlaybackState(audiobook = book, currentBookPositionSeconds = 150.0))
            harness.viewModel.uiState.test {
                assertTrue(awaitSatisfying { it.progressSeconds == 150.0 }.hasProgress)
                cancelAndIgnoreRemainingEvents()
            }
        }

    private val session =
        LoginSession(
            accessToken = "token",
            refreshToken = null,
            userId = null,
            username = "reader",
            baseUrl = "https://abs.example.com",
        )

    @Test
    fun `with nothing cached and the server out of reach, the page says so, and Retry tries again`() =
        runTest {
            val refresh = mockk<RefreshAudiobookDetailUseCase>()
            coEvery { refresh(any(), any(), any(), any()) } returns DomainResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE)
            val harness = createHarness(session = session, refreshAudiobookDetail = refresh, cached = false)
            harness.viewModel.uiState.test {
                awaitSatisfying { it.loadFailed }
                harness.viewModel.retry()
                awaitSatisfying { !it.loadFailed }
                awaitSatisfying { it.loadFailed }
                cancelAndIgnoreRemainingEvents()
            }
            coVerify(exactly = 2) { refresh(any(), any(), any(), any()) }
        }

    @Test
    fun `a cached book shows even when the refresh fails`() =
        runTest {
            val refresh = mockk<RefreshAudiobookDetailUseCase>()
            coEvery { refresh(any(), any(), any(), any()) } returns DomainResult.Failure(CatalogError.NETWORK)
            val harness = createHarness(session = session, refreshAudiobookDetail = refresh)
            harness.viewModel.uiState.test {
                val loaded = awaitSatisfying { it.audiobook != null }
                assertEquals(false, loaded.loadFailed)
                cancelAndIgnoreRemainingEvents()
            }
        }

    private fun succeedingRefresh(): RefreshAudiobookDetailUseCase {
        val refresh = mockk<RefreshAudiobookDetailUseCase>()
        coEvery { refresh(any(), any(), any(), any()) } returns DomainResult.Success(Unit)
        return refresh
    }

    @Test
    fun `continue listening resumes the playing book instead of pausing it`() =
        runTest {
            val harness = createHarness(playback = PlaybackState(audiobook = book, isPlaying = true))
            harness.viewModel.playBook()
            verify { harness.playbackConnection.play() }
            verify(exactly = 0) { harness.playbackConnection.pause() }
        }

    @Test
    fun `continue listening starts a book that is not active`() =
        runTest {
            val harness = createHarness()
            harness.viewModel.playBook()
            verify { harness.playbackConnection.playAudiobook(book) }
        }

    @Test
    fun `starting a book hands the player its known position to show while it loads`() =
        runTest {
            val harness = createHarness(cachedShelf = listOf(book.copy(progressSeconds = 150.0)))
            harness.viewModel.uiState.test {
                awaitSatisfying { it.audiobook != null && it.progressSeconds == 150.0 }
                harness.viewModel.playBook()
                verify { harness.playbackConnection.playAudiobook(book.copy(progressSeconds = 150.0)) }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `the chapter in progress continues where the book left off`() =
        runTest {
            val harness = createHarness(playback = PlaybackState(audiobook = book, currentBookPositionSeconds = 150.0))
            harness.viewModel.uiState.test {
                awaitSatisfying { it.chapters.isNotEmpty() && it.progressSeconds == 150.0 }
                harness.viewModel.playChapter(chapters[1])
                verify { harness.playbackConnection.play() }
                verify(exactly = 0) { harness.playbackConnection.seekToBookSeconds(any(), any()) }
                assertNull(harness.viewModel.uiState.value.pendingPlayFrom)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `another chapter asks before replacing progress and plays from its start once confirmed`() =
        runTest {
            val harness = createHarness(playback = PlaybackState(audiobook = book, currentBookPositionSeconds = 150.0))
            harness.viewModel.uiState.test {
                awaitSatisfying { it.chapters.isNotEmpty() && it.progressSeconds == 150.0 }
                harness.viewModel.playChapter(chapters[2])
                awaitSatisfying { it.pendingPlayFrom == PlayFrom.Chapter("book-1", chapters[2]) }
                verify(exactly = 0) { harness.playbackConnection.seekToBookSeconds(any(), any()) }
                verify(exactly = 0) { harness.playbackConnection.play() }
                harness.viewModel.confirmPlayFrom()
                awaitSatisfying { it.pendingPlayFrom == null }
                verifyOrder {
                    harness.playbackConnection.seekToBookSeconds(200.0, "book-1")
                    harness.playbackConnection.play()
                }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `dismissing the chapter confirmation keeps the progress`() =
        runTest {
            val harness = createHarness(playback = PlaybackState(audiobook = book, currentBookPositionSeconds = 150.0))
            harness.viewModel.uiState.test {
                awaitSatisfying { it.chapters.isNotEmpty() && it.progressSeconds == 150.0 }
                harness.viewModel.playChapter(chapters[0])
                awaitSatisfying { it.pendingPlayFrom == PlayFrom.Chapter("book-1", chapters[0]) }
                harness.viewModel.dismissPlayFrom()
                awaitSatisfying { it.pendingPlayFrom == null }
                verify(exactly = 0) { harness.playbackConnection.seekToBookSeconds(any(), any()) }
                verify(exactly = 0) { harness.playbackConnection.play() }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `a chapter of a book without progress plays from its start right away`() =
        runTest {
            val harness = createHarness()
            harness.viewModel.uiState.test {
                awaitSatisfying { it.chapters.isNotEmpty() }
                harness.viewModel.playChapter(chapters[1])
                verify { harness.playbackConnection.playAudiobook(book, 100.0) }
                assertNull(harness.viewModel.uiState.value.pendingPlayFrom)
                cancelAndIgnoreRemainingEvents()
            }
        }

    private fun TestScope.eventsOf(viewModel: BookDetailsViewModel): List<BookDetailsUiEvent> {
        val events = mutableListOf<BookDetailsUiEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.events.toList(events) }
        return events
    }

    @Test
    fun `starting the book opens the full player`() =
        runTest {
            val harness = createHarness()
            val events = eventsOf(harness.viewModel)
            harness.viewModel.playBook()
            verify { harness.playbackConnection.playAudiobook(book) }
            assertEquals(listOf(BookDetailsUiEvent.OpenPlayer), events)
        }

    @Test
    fun `resuming the loaded book opens the full player too`() =
        runTest {
            val harness = createHarness(playback = PlaybackState(audiobook = book))
            val events = eventsOf(harness.viewModel)
            harness.viewModel.playBook()
            verify { harness.playbackConnection.play() }
            assertEquals(listOf(BookDetailsUiEvent.OpenPlayer), events)
        }

    @Test
    fun `a chapter that plays right away opens the full player`() =
        runTest {
            val harness = createHarness()
            val events = eventsOf(harness.viewModel)
            harness.viewModel.uiState.test {
                awaitSatisfying { it.chapters.isNotEmpty() }
                harness.viewModel.playChapter(chapters[1])
                assertEquals(listOf(BookDetailsUiEvent.OpenPlayer), events)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `a chapter that asks first opens the full player only once confirmed`() =
        runTest {
            val harness = createHarness(playback = PlaybackState(audiobook = book, currentBookPositionSeconds = 150.0))
            val events = eventsOf(harness.viewModel)
            harness.viewModel.uiState.test {
                awaitSatisfying { it.chapters.isNotEmpty() && it.progressSeconds == 150.0 }
                harness.viewModel.playChapter(chapters[2])
                awaitSatisfying { it.pendingPlayFrom == PlayFrom.Chapter("book-1", chapters[2]) }
                assertEquals(emptyList<BookDetailsUiEvent>(), events)
                harness.viewModel.confirmPlayFrom()
                assertEquals(listOf(BookDetailsUiEvent.OpenPlayer), events)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `a dismissed chapter switch leaves the player closed`() =
        runTest {
            val harness = createHarness(playback = PlaybackState(audiobook = book, currentBookPositionSeconds = 150.0))
            val events = eventsOf(harness.viewModel)
            harness.viewModel.uiState.test {
                awaitSatisfying { it.chapters.isNotEmpty() && it.progressSeconds == 150.0 }
                harness.viewModel.playChapter(chapters[0])
                awaitSatisfying { it.pendingPlayFrom == PlayFrom.Chapter("book-1", chapters[0]) }
                harness.viewModel.dismissPlayFrom()
                awaitSatisfying { it.pendingPlayFrom == null }
                assertEquals(emptyList<BookDetailsUiEvent>(), events)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `surfaces chapter and book download states`() =
        runTest {
            val harness =
                createHarness(
                    downloads =
                        listOf(
                            download(0, DownloadStatus.COMPLETED, 60, 60),
                            download(1, DownloadStatus.DOWNLOADING, 30, 60),
                        ),
                )
            harness.viewModel.uiState.test {
                val loaded =
                    awaitSatisfying { state ->
                        state.audiobook != null &&
                            state.chapterDownloads.any { it.status == DownloadButtonStatus.DOWNLOADING }
                    }
                assertEquals(
                    listOf(
                        DownloadButtonStatus.DOWNLOADING,
                        DownloadButtonStatus.DOWNLOADING,
                        DownloadButtonStatus.NOT_DOWNLOADED,
                    ),
                    loaded.chapterDownloads.map { it.status },
                )
                assertEquals(0.75f, loaded.chapterDownloads[0].progressFraction)
                // only some of the book's tracks were asked for: chapter downloads, not the book's
                assertEquals(DownloadButtonStatus.NOT_DOWNLOADED, loaded.bookDownload.status)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `downloadBook passes the live position`() =
        runTest {
            val harness =
                createHarness(
                    playback =
                        PlaybackState(
                            audiobook = book,
                            isPlaying = true,
                            currentBookPositionSeconds = 150.0,
                        ),
                )
            harness.viewModel.uiState.test {
                awaitSatisfying { it.audiobook != null && it.progressSeconds == 150.0 }
                harness.viewModel.downloadBook()
                coVerify {
                    harness.downloadBook(
                        "lib-1",
                        "book-1",
                        150.0,
                        false,
                        false,
                    )
                }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `download and cancel actions delegate with the book and index`() =
        runTest {
            val harness = createHarness()
            harness.viewModel.uiState.test {
                awaitSatisfying { it.audiobook != null }
                harness.viewModel.onChapterDownload(ChapterDownloadAction.Download(1))
                harness.viewModel.onChapterDownload(ChapterDownloadAction.Cancel(2))
                harness.viewModel.cancelBookDownload()
                coVerify { harness.downloadChapter("lib-1", "book-1", 1, false) }
                coVerify { harness.cancelChapterDownload("lib-1", "book-1", 2) }
                coVerify { harness.cancelBookDownload("book-1") }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `request and confirm chapter delete`() =
        runTest {
            val harness =
                createHarness(
                    downloads =
                        listOf(
                            download(0, DownloadStatus.COMPLETED, 60, 60),
                            download(1, DownloadStatus.COMPLETED, 60, 60),
                        ),
                )
            harness.viewModel.uiState.test {
                awaitSatisfying { it.audiobook != null && it.chapterDownloads.any { s -> s.downloadedBytes > 0 } }
                harness.viewModel.onChapterDownload(ChapterDownloadAction.Delete(0))
                assertEquals(
                    // chapter 1 shares the second file, so its download goes too
                    DeleteDownloadTarget.Chapter(0, "Ch 1", 120L, sharedWith = 1),
                    awaitItem().pendingDelete,
                )
                harness.viewModel.confirmDelete()
                assertNull(awaitItem().pendingDelete)
                coVerify { harness.deleteChapterDownload("lib-1", "book-1", 0) }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `dismiss delete closes without deleting`() =
        runTest {
            val harness = createHarness()
            harness.viewModel.uiState.test {
                awaitSatisfying { it.audiobook != null }
                harness.viewModel.requestDeleteBook()
                assertEquals(
                    DeleteDownloadTarget.Book("Dune", 0L),
                    awaitItem().pendingDelete,
                )
                harness.viewModel.dismissDelete()
                assertNull(awaitItem().pendingDelete)
                coVerify(exactly = 0) { harness.deleteBookDownload(any()) }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `confirm book delete deletes the book download`() =
        runTest {
            val harness =
                createHarness(
                    downloads = listOf(download(0, DownloadStatus.COMPLETED, 60, 60)),
                )
            harness.viewModel.uiState.test {
                awaitSatisfying { it.audiobook != null && it.bookDownload.downloadedBytes == 60L }
                harness.viewModel.requestDeleteBook()
                assertEquals(
                    DeleteDownloadTarget.Book("Dune", 60L),
                    awaitItem().pendingDelete,
                )
                harness.viewModel.confirmDelete()
                coVerify { harness.deleteBookDownload("book-1") }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `the book's info from its detail reaches the page`() =
        runTest {
            val harness =
                createHarness(
                    detail =
                        AudiobookDetail(
                            audiobook = book,
                            description = "Desert epic.",
                            chapters = chapters,
                            tracks = tracks,
                            refreshedAtMillis = 0L,
                            narrators = listOf("Scott Brick"),
                            seriesName = "Dune Saga",
                            seriesSequence = "1",
                            genres = listOf("Science Fiction"),
                            publishedYear = "1965",
                            language = "English",
                            sizeBytes = 512_000_000L,
                        ),
                )
            harness.viewModel.uiState.test {
                val loaded = awaitSatisfying { it.audiobook != null && it.info.description != null }
                assertEquals(
                    BookInfo(
                        description = "Desert epic.",
                        narrators = listOf("Scott Brick"),
                        seriesName = "Dune Saga",
                        seriesSequence = "1",
                        genres = listOf("Science Fiction"),
                        publishedYear = "1965",
                        language = "English",
                        sizeBytes = 512_000_000L,
                    ),
                    loaded.info,
                )
                assertEquals(listOf("Frank Herbert"), loaded.authors)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `a book finished on the server reads finished, and Play starts it over`() =
        runTest {
            val harness =
                createHarness(
                    session = session,
                    refreshAudiobookDetail = succeedingRefresh(),
                    serverProgress = PlaybackProgress(300.0, 300.0, isFinished = true, lastUpdateMillis = 5L, finishedAtMillis = 4L),
                )
            harness.viewModel.uiState.test {
                val loaded = awaitSatisfying { it.audiobook != null && it.isFinished }
                assertEquals(1f, loaded.bookProgress)
                assertEquals(4L, loaded.finishedAtMillis)
                assertFalse(loaded.hasProgress)
                assertNull(loaded.secondsLeft)
                harness.viewModel.playBook()
                verify { harness.playbackConnection.playAudiobook(book, startPositionSeconds = 0.0) }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `Undo tapped after leaving Book Details still puts the book back`() =
        runTest {
            val harness = createHarness(playback = PlaybackState(audiobook = book, currentBookPositionSeconds = 150.0))
            harness.viewModel.uiState.test {
                awaitSatisfying { it.audiobook != null && it.totalSeconds > 0 }
                harness.viewModel.markFinished()
                awaitSatisfying { it.isFinished }
                cancelAndIgnoreRemainingEvents()
            }
            val undo =
                harness.snackbar.messages
                    .first()
                    .action!!
            harness.viewModel.viewModelScope.cancel() // Back: the page is gone, its snackbar isn't
            undo.onAction()
            coVerify { harness.setBookPosition("lib-1", "book-1", 150.0, 300.0, null, true, SIGN_IN) }
        }

    @Test
    fun `leaving Book Details while Mark finished is saving still saves it`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val setBookPosition = mockk<SetBookPositionUseCase>()
            coEvery { setBookPosition(any(), any(), any(), any(), any(), any(), any()) } coAnswers {
                gate.await()
                ProgressSaveResult.SAVED
            }
            val harness = createHarness(setBookPosition = setBookPosition)
            harness.viewModel.uiState.test {
                awaitSatisfying { it.audiobook != null && it.totalSeconds > 0 }
                harness.viewModel.markFinished()
                awaitSatisfying { it.isFinished }
                cancelAndIgnoreRemainingEvents()
            }
            harness.viewModel.viewModelScope.cancel()
            gate.complete(Unit)
            // the save finished, and offered its Undo, after the page was gone
            assertEquals(
                UiText.Resource(R.string.book_details_marked_finished),
                harness.snackbar.messages
                    .first()
                    .text,
            )
        }

    @Test
    fun `a progress fetch sent before Mark finished can't undo it when it comes back`() =
        runTest {
            val answer = CompletableDeferred<PlaybackProgress?>()
            val fetch = mockk<FetchPlaybackProgressUseCase>()
            coEvery { fetch(any(), any(), any()) } coAnswers { answer.await() }
            val harness = createHarness(session = session, refreshAudiobookDetail = succeedingRefresh(), fetchProgress = fetch)
            harness.viewModel.uiState.test {
                awaitSatisfying { it.audiobook != null && it.totalSeconds > 0 }
                harness.viewModel.markFinished()
                awaitSatisfying { it.isFinished }
                // the record from before Mark finished: in progress at 2:00
                answer.complete(PlaybackProgress(120.0, 300.0, isFinished = false, lastUpdateMillis = 1L))
                advanceUntilIdle()
                assertTrue(harness.viewModel.uiState.value.isFinished)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `a progress fetch sent after Mark finished, while its save waits to be queued, can't undo it`() =
        runTest {
            // the detail refresh is out when the listener taps Mark finished, whose save then waits
            // behind another save on the network, so the fetch after the refresh finds nothing queued
            val refreshed = CompletableDeferred<DomainResult<Unit>>()
            val refresh = mockk<RefreshAudiobookDetailUseCase>()
            coEvery { refresh(any(), any(), any(), any()) } coAnswers { refreshed.await() }
            val setBookPosition = mockk<SetBookPositionUseCase>()
            coEvery { setBookPosition(any(), any(), any(), any(), any(), any(), any()) } coAnswers { awaitCancellation() }
            val harness =
                createHarness(
                    session = session,
                    refreshAudiobookDetail = refresh,
                    // what the server had before the tap: in progress at 2:00
                    serverProgress = PlaybackProgress(120.0, 300.0, isFinished = false, lastUpdateMillis = NOW_MILLIS - 60_000L),
                    setBookPosition = setBookPosition,
                )
            harness.viewModel.uiState.test {
                awaitSatisfying { it.audiobook != null && it.totalSeconds > 0 }
                harness.viewModel.markFinished()
                awaitSatisfying { it.isFinished }
                refreshed.complete(DomainResult.Success(Unit))
                advanceUntilIdle()
                assertTrue(harness.viewModel.uiState.value.isFinished)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `a place saved after the change, on another device, still shows when it comes back`() =
        runTest {
            val refreshed = CompletableDeferred<DomainResult<Unit>>()
            val refresh = mockk<RefreshAudiobookDetailUseCase>()
            coEvery { refresh(any(), any(), any(), any()) } coAnswers { refreshed.await() }
            val setBookPosition = mockk<SetBookPositionUseCase>()
            coEvery { setBookPosition(any(), any(), any(), any(), any(), any(), any()) } coAnswers { awaitCancellation() }
            val harness =
                createHarness(
                    session = session,
                    refreshAudiobookDetail = refresh,
                    serverProgress = PlaybackProgress(200.0, 300.0, isFinished = false, lastUpdateMillis = NOW_MILLIS + 60_000L),
                    setBookPosition = setBookPosition,
                )
            harness.viewModel.uiState.test {
                awaitSatisfying { it.audiobook != null && it.totalSeconds > 0 }
                harness.viewModel.markFinished()
                awaitSatisfying { it.isFinished }
                refreshed.complete(DomainResult.Success(Unit))
                val shown = awaitSatisfying { !it.isFinished }
                assertEquals(200.0, shown.progressSeconds, 0.0)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `a change the server turns down goes back, and says so`() =
        runTest {
            val setBookPosition = mockk<SetBookPositionUseCase>()
            coEvery { setBookPosition(any(), any(), any(), any(), any(), any(), any()) } returns ProgressSaveResult.NOT_SAVED
            val harness = createHarness(setBookPosition = setBookPosition)
            harness.viewModel.uiState.test {
                awaitSatisfying { it.audiobook != null && it.totalSeconds > 0 }
                harness.viewModel.markFinished()
                awaitSatisfying { !it.isFinished }
                harness.snackbar.messages.test {
                    val message = awaitItem()
                    assertEquals(UiText.Resource(R.string.book_details_change_not_saved), message.text)
                    assertNull(message.action)
                }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `an Undo is for the sign-in that made the change, and one that can't be kept goes back and says so`() =
        runTest {
            val setBookPosition = mockk<SetBookPositionUseCase>()
            // the change is saved; by the time Undo is tapped, it's another sign-in's
            coEvery { setBookPosition(any(), any(), any(), any(), any(), any(), any()) } returnsMany
                listOf(ProgressSaveResult.SAVED, ProgressSaveResult.NOT_SAVED)
            val harness =
                createHarness(
                    playback = PlaybackState(audiobook = book, currentBookPositionSeconds = 150.0),
                    setBookPosition = setBookPosition,
                )
            harness.viewModel.uiState.test {
                awaitSatisfying { it.audiobook != null && it.totalSeconds > 0 }
                harness.viewModel.markFinished()
                awaitSatisfying { it.isFinished }
                harness.snackbar.messages.test {
                    awaitItem().action!!.onAction()
                    assertEquals(UiText.Resource(R.string.book_details_undo_not_saved), awaitItem().text)
                }
                coVerify { setBookPosition("lib-1", "book-1", 150.0, 300.0, null, true, SIGN_IN) }
                // the change stands, so the page shows it again
                awaitSatisfying { it.isFinished }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `with no one signed in when it's asked for, a change isn't tried and goes back`() =
        runTest {
            val harness = createHarness(signedInWhenAsked = null)
            harness.viewModel.uiState.test {
                awaitSatisfying { it.audiobook != null && it.totalSeconds > 0 }
                harness.viewModel.markFinished()
                harness.snackbar.messages.test {
                    assertEquals(UiText.Resource(R.string.book_details_change_not_saved), awaitItem().text)
                }
                assertFalse(harness.viewModel.uiState.value.isFinished)
                coVerify(exactly = 0) { harness.setBookPosition(any(), any(), any(), any(), any(), any(), any()) }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `marking finished stops the player that has the book, saves the end, and Undo puts the place back`() =
        runTest {
            val harness =
                createHarness(
                    playback = PlaybackState(audiobook = book, isPlaying = true, currentBookPositionSeconds = 150.0),
                )
            harness.viewModel.uiState.test {
                awaitSatisfying { it.audiobook != null && it.totalSeconds > 0 }
                harness.viewModel.markFinished()
                verify { harness.playbackConnection.stopWithoutSaving() }
                coVerify { harness.setBookPosition("lib-1", "book-1", 300.0, 300.0, NOW_MILLIS, false, SIGN_IN) }
                assertEquals(NOW_MILLIS, awaitSatisfying { it.isFinished }.finishedAtMillis)
                harness.snackbar.messages.test {
                    val message = awaitItem()
                    assertEquals(UiText.Resource(R.string.book_details_marked_finished), message.text)
                    assertEquals(UiText.Resource(R.string.undo), message.action?.label)
                    message.action?.onAction?.invoke()
                }
                coVerify { harness.setBookPosition("lib-1", "book-1", 150.0, 300.0, null, true, SIGN_IN) }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `resetting puts the book at its start, and a finished one says marked not finished`() =
        runTest {
            val harness =
                createHarness(
                    session = session,
                    refreshAudiobookDetail = succeedingRefresh(),
                    serverProgress = PlaybackProgress(300.0, 300.0, isFinished = true, lastUpdateMillis = 5L),
                )
            harness.viewModel.uiState.test {
                awaitSatisfying { it.audiobook != null && it.isFinished }
                harness.viewModel.resetProgress()
                val reset = awaitSatisfying { !it.isFinished }
                assertEquals(0.0, reset.progressSeconds, 0.0)
                verify(exactly = 0) { harness.playbackConnection.stopWithoutSaving() }
                coVerify { harness.setBookPosition("lib-1", "book-1", 0.0, 300.0, null, false, SIGN_IN) }
                assertNull(reset.finishedAtMillis)
                harness.snackbar.messages.test {
                    assertEquals(UiText.Resource(R.string.book_details_marked_not_finished), awaitItem().text)
                }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `undoing a mark not finished puts back when it was finished`() =
        runTest {
            val harness =
                createHarness(
                    session = session,
                    refreshAudiobookDetail = succeedingRefresh(),
                    serverProgress = PlaybackProgress(300.0, 300.0, isFinished = true, lastUpdateMillis = 5L, finishedAtMillis = 4L),
                )
            harness.viewModel.uiState.test {
                awaitSatisfying { it.audiobook != null && it.isFinished }
                harness.viewModel.resetProgress()
                awaitSatisfying { !it.isFinished }
                harness.snackbar.messages.test { awaitItem().action?.onAction?.invoke() }
                val restored = awaitSatisfying { it.isFinished }
                assertEquals(4L, restored.finishedAtMillis)
                coVerify { harness.setBookPosition("lib-1", "book-1", 300.0, 300.0, 4L, false, SIGN_IN) }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `playing from a bookmark asks first when it would leave the listener's place`() =
        runTest {
            val mark = Bookmark("book-1", 210.0, "Spice", 1L)
            val harness =
                createHarness(
                    cachedShelf = listOf(book.copy(progressSeconds = 50.0)),
                    bookmarks = FakeBookmarkRepository(listOf(mark)),
                )
            harness.viewModel.uiState.test {
                awaitSatisfying { it.audiobook != null && it.progressSeconds > 0 && it.bookmarks == listOf(mark) }
                harness.viewModel.playBookmark(mark)
                awaitSatisfying { it.pendingPlayFrom == PlayFrom.AtBookmark(mark) }
                harness.viewModel.confirmPlayFrom()
                awaitSatisfying { it.pendingPlayFrom == null }
                verify { harness.playbackConnection.playAudiobook(book, startPositionSeconds = 210.0) }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `bookmarks rename through the dialog, and delete with Undo`() =
        runTest {
            val mark = Bookmark("book-1", 210.0, "Spice", 1L)
            val repository = FakeBookmarkRepository(listOf(mark))
            val harness = createHarness(bookmarks = repository)
            harness.viewModel.uiState.test {
                awaitSatisfying { it.bookmarks == listOf(mark) }
                harness.viewModel.requestRenameBookmark(mark)
                awaitSatisfying { it.bookmarkToRename == mark }
                harness.viewModel.renameBookmark(mark, "Melange")
                awaitSatisfying { it.bookmarkToRename == null && it.bookmarks.single().title == "Melange" }
                // in the bookmarks sheet while it's open, so through the screen's bookmark messages
                harness.viewModel.bookmarkMessages.test {
                    harness.viewModel.deleteBookmark(repository.bookmarks.value.single())
                    val message = awaitItem()
                    assertEquals(UiText.Resource(R.string.bookmark_deleted), message.text)
                    message.action?.onAction?.invoke()
                }
                awaitSatisfying { it.bookmarks.singleOrNull()?.title == "Melange" }
                cancelAndIgnoreRemainingEvents()
            }
        }

    private companion object {
        const val NOW_MILLIS = 1_795_000_000_000L
        const val SIGN_IN = "sign-in-1"
    }
}
