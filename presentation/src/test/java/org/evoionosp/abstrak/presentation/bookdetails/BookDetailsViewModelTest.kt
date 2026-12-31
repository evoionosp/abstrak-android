package org.evoionosp.abstrak.presentation.bookdetails
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.cash.turbine.Event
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookDetail
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookTrack
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.playback.PlaybackPositionCalculator
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveAudiobookDetailUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveAudiobookUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveBookProgressUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.ProgressSaveResult
import org.evoionosp.abstrak.domain.audiobook.usecase.RefreshAudiobookDetailUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.RefreshBookProgressUseCase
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
import org.evoionosp.abstrak.domain.server.AskedByUser
import org.evoionosp.abstrak.domain.server.ServerReachability
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.usecase.GetCurrentSessionUseCase
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.testing.EnglishNames
import org.evoionosp.abstrak.domain.testing.FakeAudiobookRepository
import org.evoionosp.abstrak.domain.testing.FakeBookmarkRepository
import org.evoionosp.abstrak.domain.testing.FakeBookmarkSyncScheduler
import org.evoionosp.abstrak.domain.testing.FakeServerReachability
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.domain.time.WallClock
import org.evoionosp.abstrak.playback.PlaybackConnection
import org.evoionosp.abstrak.playback.PlaybackState
import org.evoionosp.abstrak.playback.PlaybackStatus
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.snackbar.SnackbarType
import org.evoionosp.abstrak.presentation.ui.action.InFlightActions
import org.evoionosp.abstrak.presentation.ui.book.BookPlaceEditor
import org.evoionosp.abstrak.presentation.ui.book.PlayFrom
import org.evoionosp.abstrak.presentation.ui.bookmark.BookmarkInteractions
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogAvailability
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogAvailabilitySource
import org.evoionosp.abstrak.presentation.ui.download.ChapterDownloadAction
import org.evoionosp.abstrak.presentation.ui.download.ChapterDownloads
import org.evoionosp.abstrak.presentation.ui.download.DeleteDownloadTarget
import org.evoionosp.abstrak.presentation.ui.download.DownloadButtonStatus
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarMessage
import org.evoionosp.abstrak.presentation.ui.message.UiText
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
        /** The device's records of where the user is in each book, which the page follows. */
        val catalog: FakeAudiobookRepository,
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
        refreshAudiobookDetail: RefreshAudiobookDetailUseCase = signedOutRefresh(),
        deviceProgress: PlaybackProgress? = null,
        serverProgress: PlaybackProgress? = null,
        detail: AudiobookDetail? = null,
        bookmarks: FakeBookmarkRepository = FakeBookmarkRepository(),
        setBookPosition: SetBookPositionUseCase? = null,
        cached: Boolean = true,
        signedInWhenAsked: LoginSession? = this.session.copy(signInId = SIGN_IN),
        summary: Audiobook? = null,
        reachability: ServerReachability = FakeServerReachability(),
        /** Whether the device was read for the book just before its page opened, as the app opens it. */
        readFirst: Boolean = false,
        /** Whether the phone is online, as the app knows it. */
        availability: MutableStateFlow<CatalogAvailability> = MutableStateFlow(CatalogAvailability()),
        downloadUpdates: Flow<List<TrackDownload>> = flowOf(downloads),
        catalogUpdates: Flow<Audiobook?> = flowOf(summary),
        detailUpdates: Flow<AudiobookDetail?>? = null,
    ): Harness {
        val playbackConnection = mockk<PlaybackConnection>(relaxUnitFun = true)
        val playbackState = MutableStateFlow(playback)
        every { playbackConnection.playbackState } returns playbackState
        every { playbackConnection.stopWithoutSaving() } answers { playbackState.value = PlaybackState() }
        val observeAudiobookDetail = mockk<ObserveAudiobookDetailUseCase>()
        val localDetails =
            detailUpdates ?: if (!cached) {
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
        every { observeAudiobookDetail(any(), any()) } returns localDetails
        val observeAudiobook = mockk<ObserveAudiobookUseCase>()
        every { observeAudiobook(any(), any()) } returns catalogUpdates
        // the fetch keeps the server's newer record on the device, as the real repository does
        val catalog = FakeAudiobookRepository(fetchProgressResult = DomainResult.Success(serverProgress))
        deviceProgress?.let { catalog.deviceProgress.value = mapOf("book-1" to it) }
        val getValidSession = mockk<GetValidSessionUseCase>()
        coEvery { getValidSession() } returns session
        val observeBookDownloads = mockk<ObserveBookDownloadsUseCase>()
        every { observeBookDownloads(any()) } returns downloadUpdates
        val downloadBook = mockk<DownloadBookUseCase>()
        coEvery { downloadBook(any(), any(), any(), any()) } returns DownloadBookResult.Enqueued(1)
        val downloadChapter = mockk<DownloadChapterUseCase>()
        coEvery { downloadChapter(any(), any(), any()) } returns DownloadChapterResult.Enqueued(1)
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
        val snapshot =
            BookDetailsSnapshot(
                observeAudiobook,
                observeAudiobookDetail,
                ObserveBookProgressUseCase(catalog),
                ObserveBookmarksUseCase(bookmarks),
                observeBookDownloads,
            )
        if (readFirst) runBlocking { snapshot.read(summary ?: book) }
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
                observeAudiobook = observeAudiobook,
                refreshAudiobookDetail = refreshAudiobookDetail,
                refreshBookProgress = RefreshBookProgressUseCase(catalog, getValidSession),
                observeBookProgress = ObserveBookProgressUseCase(catalog),
                serverReachability = reachability,
                catalogAvailability = mockk<CatalogAvailabilitySource> { every { this@mockk.availability } returns availability },
                downloads =
                    BookDownloads(
                        byChapter =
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
                        snackbar = snackbar,
                        appScope = appScope,
                        mainDispatcher = dispatcher,
                    ),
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
                        add = AddBookmarkUseCase(bookmarks, scheduler, WallClock { 1L }, EnglishNames),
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
                snapshot = snapshot,
                positionCalculator = PlaybackPositionCalculator(),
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
            catalog = catalog,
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
            coEvery { refresh(any(), any()) } coAnswers { awaitCancellation() }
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
            coVerify { refresh("lib-1", "book-1") }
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
    fun `the device's record of the book counts at once, before the server answers or offline`() =
        runTest {
            val harness = createHarness(deviceProgress = PlaybackProgress(150.0, 300.0, isFinished = false, lastUpdateMillis = 10L))
            harness.viewModel.uiState.test {
                assertTrue(awaitSatisfying { it.progressSeconds == 150.0 }.hasProgress)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `offline, a book's place, or that it's finished, shows at once from the device, on the shelf or not`() =
        runTest {
            val offline = mockk<RefreshAudiobookDetailUseCase>()
            coEvery { offline(any(), any()) } returns DomainResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE)
            val finished = PlaybackProgress(300.0, 300.0, isFinished = true, lastUpdateMillis = 10L, finishedAtMillis = 9L)
            val harness = createHarness(session = session, refreshAudiobookDetail = offline, deviceProgress = finished)
            harness.catalog.fetchProgressResult = DomainResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE)
            harness.viewModel.uiState.test {
                val shown = awaitSatisfying { it.audiobook != null && it.isFinished }
                assertEquals(9L, shown.finishedAtMillis)
                assertEquals(1f, shown.bookProgress)
                assertFalse(shown.hasProgress)
                // listened to again on another device, as the next read of the server's records found
                harness.catalog.deviceProgress.value = mapOf("book-1" to PlaybackProgress(75.0, 300.0, false, lastUpdateMillis = 20L))
                val place = awaitSatisfying { !it.isFinished }
                assertEquals(75.0, place.progressSeconds, 0.0)
                assertNull(place.finishedAtMillis)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `the server's newer record wins over the device's`() =
        runTest {
            val harness =
                createHarness(
                    session = session,
                    refreshAudiobookDetail = succeedingRefresh(),
                    deviceProgress = PlaybackProgress(150.0, 300.0, isFinished = false, lastUpdateMillis = 10L),
                    serverProgress = PlaybackProgress(120.0, 300.0, isFinished = false, lastUpdateMillis = 20L),
                )
            harness.viewModel.uiState.test {
                assertTrue(awaitSatisfying { it.progressSeconds == 120.0 }.hasProgress)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `a book finished since has nothing to continue, though the device had a place`() =
        runTest {
            val harness =
                createHarness(
                    session = session,
                    refreshAudiobookDetail = succeedingRefresh(),
                    deviceProgress = PlaybackProgress(150.0, 300.0, isFinished = false, lastUpdateMillis = 10L),
                    serverProgress = PlaybackProgress(300.0, 300.0, isFinished = true, lastUpdateMillis = 20L),
                )
            harness.viewModel.uiState.test {
                val state = awaitSatisfying { it.audiobook != null }
                assertEquals(0.0, state.progressSeconds, 0.0)
                assertFalse(state.hasProgress)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `Pause pauses the book playing here and leaves the page open`() =
        runTest {
            val playing = PlaybackState(audiobook = book, status = PlaybackStatus.PLAYING, currentBookPositionSeconds = 150.0)
            val harness = createHarness(playback = playing)
            val events = eventsOf(harness.viewModel)
            harness.viewModel.uiState.test {
                awaitSatisfying { it.isPlaying }
                harness.viewModel.pause()
                verify(exactly = 1) { harness.playbackConnection.pause() }
                assertTrue("no Now Playing", events.isEmpty())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `the second tap of a double tap on Pause doesn't play the book again`() =
        runTest {
            val playing = PlaybackState(audiobook = book, status = PlaybackStatus.PLAYING, currentBookPositionSeconds = 150.0)
            val harness = createHarness(playback = playing)
            val events = eventsOf(harness.viewModel)
            harness.viewModel.uiState.test {
                awaitSatisfying { it.isPlaying }
                harness.viewModel.pause()
                harness.viewModel.playBook()
                verify(exactly = 0) { harness.playbackConnection.play() }
                assertTrue("no Now Playing", events.isEmpty())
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

    @Test
    fun `a book the player has paused, finished on another device since, shows finished, and Listen again starts it over`() =
        runTest {
            val finishedElsewhere = PlaybackProgress(300.0, 300.0, isFinished = true, lastUpdateMillis = 2_000L, finishedAtMillis = 2_000L)
            val harness =
                createHarness(
                    playback = PlaybackState(audiobook = book, currentBookPositionSeconds = 150.0, placeUpdatedAtMillis = 1_000L),
                    deviceProgress = finishedElsewhere,
                )
            harness.viewModel.uiState.test {
                val state = awaitSatisfying { it.isFinished }
                assertFalse(state.hasProgress)
                assertEquals(2_000L, state.finishedAtMillis)
                harness.viewModel.playBook()
                verifyOrder {
                    harness.playbackConnection.seekToBookSeconds(0.0, "book-1")
                    harness.playbackConnection.play()
                }
                verify(exactly = 0) { harness.playbackConnection.playAudiobook(any(), any()) }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `the player's place, newer than a finished record, stands for a book played again`() =
        runTest {
            val finished = PlaybackProgress(300.0, 300.0, isFinished = true, lastUpdateMillis = 2_000L, finishedAtMillis = 2_000L)
            val harness =
                createHarness(
                    playback = PlaybackState(audiobook = book, currentBookPositionSeconds = 150.0, placeUpdatedAtMillis = 3_000L),
                    deviceProgress = finished,
                )
            harness.viewModel.uiState.test {
                val state = awaitSatisfying { it.progressSeconds == 150.0 }
                assertFalse(state.isFinished)
                assertTrue(state.hasProgress)
                cancelAndIgnoreRemainingEvents()
            }
        }

    /** Where the device last had the book, before anything on the page. */
    private fun place(seconds: Double) = PlaybackProgress(seconds, 300.0, isFinished = false, lastUpdateMillis = 10L)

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
            val retryAnswer = CompletableDeferred<DomainResult<Unit>>()
            coEvery { refresh(any(), any()) } coAnswers {
                if (AskedByUser.isCurrent()) retryAnswer.await() else DomainResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE)
            }
            val harness = createHarness(session = session, refreshAudiobookDetail = refresh, cached = false)
            harness.viewModel.uiState.test {
                awaitSatisfying { it.loadFailed }
                harness.viewModel.retry()
                awaitSatisfying { !it.loadFailed }
                retryAnswer.complete(DomainResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE))
                awaitSatisfying { it.loadFailed }
                cancelAndIgnoreRemainingEvents()
            }
            coVerify(exactly = 2) { refresh(any(), any()) }
        }

    @Test
    fun `a book never opened shows the catalog's copy at once, its details loading`() =
        runTest {
            val refresh = mockk<RefreshAudiobookDetailUseCase>()
            val answer = CompletableDeferred<DomainResult<Unit>>()
            coEvery { refresh(any(), any()) } coAnswers { answer.await() }
            val harness = createHarness(session = session, refreshAudiobookDetail = refresh, cached = false, summary = book)
            harness.viewModel.uiState.test {
                val first = awaitSatisfying { it.audiobook != null }
                assertEquals(book, first.audiobook)
                assertEquals(DetailsState.LOADING, first.details)
                assertFalse(first.loadFailed)
                answer.complete(DomainResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE))
                val unavailable = awaitSatisfying { it.details == DetailsState.UNAVAILABLE }
                // the page stays, with what the device has, rather than the error page
                assertFalse(unavailable.loadFailed)
                assertEquals(book, unavailable.audiobook)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `with the server out of reach, a book never opened says at once its details can't come, and asks anyway`() =
        runTest {
            val refresh = mockk<RefreshAudiobookDetailUseCase>()
            val answer = CompletableDeferred<DomainResult<Unit>>()
            coEvery { refresh(any(), any()) } coAnswers { answer.await() }
            val harness =
                createHarness(
                    session = session,
                    refreshAudiobookDetail = refresh,
                    cached = false,
                    summary = book,
                    reachability = FakeServerReachability(unreachable = true),
                )
            harness.viewModel.uiState.test {
                // no placeholders while a request that won't come back runs out its time
                val shown = awaitSatisfying { it.audiobook != null && it.details != DetailsState.LOADING }
                assertEquals(DetailsState.UNAVAILABLE, shown.details)
                assertFalse(shown.loadFailed)
                cancelAndIgnoreRemainingEvents()
            }
            coVerify(exactly = 1) { refresh(any(), any()) }
            answer.complete(DomainResult.Failure(CatalogError.NETWORK))
        }

    @Test
    fun `a retry is the user's, tried even while the server is out of reach, with the details loading meanwhile`() =
        runTest {
            val refresh = mockk<RefreshAudiobookDetailUseCase>()
            val asked = mutableListOf<Boolean>()
            val retried = CompletableDeferred<DomainResult<Unit>>()
            coEvery { refresh(any(), any()) } coAnswers {
                asked += AskedByUser.isCurrent()
                if (asked.size == 1) DomainResult.Failure(CatalogError.NETWORK) else retried.await()
            }
            val harness =
                createHarness(
                    session = session,
                    refreshAudiobookDetail = refresh,
                    cached = false,
                    summary = book,
                    reachability = FakeServerReachability(unreachable = true),
                )
            harness.viewModel.uiState.test {
                awaitSatisfying { it.details == DetailsState.UNAVAILABLE }
                harness.viewModel.retry()
                awaitSatisfying { it.details == DetailsState.LOADING }
                retried.complete(DomainResult.Failure(CatalogError.NETWORK))
                awaitSatisfying { it.details == DetailsState.UNAVAILABLE }
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(listOf(false, true), asked)
        }

    @Test
    fun `a retry the server doesn't answer says it couldn't reach the server, and one offline says so`() =
        runTest {
            val refresh = mockk<RefreshAudiobookDetailUseCase>()
            val retryAnswer = CompletableDeferred<DomainResult<Unit>>()
            val failures = ArrayDeque(listOf(CatalogError.NETWORK, CatalogError.CONNECTIVITY_UNAVAILABLE))
            coEvery { refresh(any(), any()) } coAnswers {
                if (AskedByUser.isCurrent() && !retryAnswer.isCompleted) {
                    retryAnswer.await()
                } else {
                    DomainResult.Failure(failures.removeFirst())
                }
            }
            val harness = createHarness(session = session, refreshAudiobookDetail = refresh, cached = false, summary = book)
            harness.snackbar.messages.test {
                harness.viewModel.uiState.test {
                    awaitSatisfying { it.details == DetailsState.UNAVAILABLE }
                    harness.viewModel.retry()
                    awaitSatisfying { it.details == DetailsState.LOADING }
                    retryAnswer.complete(DomainResult.Failure(CatalogError.NETWORK))
                    awaitSatisfying { it.details == DetailsState.UNAVAILABLE }
                    cancelAndIgnoreRemainingEvents()
                }
                assertEquals(SnackbarMessage(UiText.Resource(R.string.error_server_unreachable), SnackbarType.ERROR), awaitItem())
                harness.viewModel.retry()
                assertEquals(SnackbarMessage(UiText.Resource(R.string.error_network), SnackbarType.ERROR), awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `a book whose details are on the device has them`() =
        runTest {
            val harness = createHarness(summary = book)
            harness.viewModel.uiState.test {
                assertEquals(DetailsState.LOADED, awaitSatisfying { it.audiobook != null }.details)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `a book read from the device before its page opened is the page's first state, in full`() =
        runTest {
            val mark = Bookmark("book-1", 120.0, "The duel", createdAtMillis = 1L)
            val harness =
                createHarness(
                    readFirst = true,
                    summary = book,
                    deviceProgress = place(150.0),
                    downloads = tracks.indices.map { download(it, DownloadStatus.COMPLETED, bytesDownloaded = 10L) },
                    bookmarks = FakeBookmarkRepository(listOf(mark)),
                )
            // what the first frame reads, before anything collected the state
            val first = harness.viewModel.uiState.value
            assertEquals(book, first.audiobook)
            assertEquals(DetailsState.LOADED, first.details)
            assertEquals(chapters, first.chapters)
            assertEquals(150.0, first.progressSeconds, 0.0)
            assertEquals(1, first.currentChapterIndex)
            assertEquals(300.0, first.totalSeconds, 0.0)
            assertEquals(listOf(mark), first.bookmarks)
            assertEquals(DownloadButtonStatus.DOWNLOADED, first.bookDownload.status)
            assertEquals(chapters.size, first.chapterDownloads.size)
            assertFalse(first.loadFailed)
        }

    @Test
    fun `the page's own reads of what it opened on change nothing on screen`() =
        runTest {
            val harness =
                createHarness(
                    readFirst = true,
                    summary = book,
                    session = session,
                    refreshAudiobookDetail = succeedingRefresh(),
                    deviceProgress = place(150.0),
                    // the server's record is the device's
                    serverProgress = place(150.0),
                    downloads = listOf(download(0, DownloadStatus.COMPLETED, bytesDownloaded = 10L)),
                    bookmarks = FakeBookmarkRepository(listOf(Bookmark("book-1", 120.0, "The duel", createdAtMillis = 1L))),
                )
            val first = harness.viewModel.uiState.value
            harness.viewModel.uiState.test {
                assertEquals(first, awaitItem())
                advanceUntilIdle()
                expectNoEvents()
            }
            assertEquals(listOf("book-1"), harness.catalog.fetchedProgressBooks)
        }

    @Test
    fun `the page draws the catalog's cover, which the tap decoded, though the details are of an older version`() =
        runTest {
            val catalogCopy = book.copy(coverUrl = "https://example.com/book-1/cover?ts=2", updatedAtMillis = 2L)
            val older =
                AudiobookDetail(
                    audiobook = book.copy(coverUrl = "https://example.com/book-1/cover?ts=1", updatedAtMillis = 1L),
                    description = null,
                    chapters = chapters,
                    tracks = tracks,
                    refreshedAtMillis = 0L,
                )
            val harness = createHarness(readFirst = true, summary = catalogCopy, detail = older)
            assertEquals(
                catalogCopy.coverUrl,
                harness.viewModel.uiState.value.audiobook
                    ?.coverUrl,
            )
            harness.viewModel.uiState.test {
                assertEquals(catalogCopy.coverUrl, awaitItem().audiobook?.coverUrl)
                advanceUntilIdle()
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(
                catalogCopy.coverUrl,
                harness.viewModel.uiState.value.audiobook
                    ?.coverUrl,
            )
        }

    @Test
    fun `the first state on return no longer has downloads and bookmarks deleted while away`() =
        runTest(dispatcher) {
            val mark = Bookmark("book-1", 120.0, "The duel", createdAtMillis = 1L)
            val bookmarks = FakeBookmarkRepository(listOf(mark))
            val downloads = MutableStateFlow(listOf(download(0, DownloadStatus.COMPLETED)))
            val state =
                createHarness(readFirst = true, summary = book, bookmarks = bookmarks, downloadUpdates = downloads)
                    .viewModel.uiState
            val screen = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { state.collect {} }
            assertEquals(listOf(mark), state.value.bookmarks)
            assertTrue(state.value.hasDownloadedAudio)
            screen.cancel()
            advanceTimeBy(10_001)
            bookmarks.bookmarks.value = emptyList()
            downloads.value = emptyList()
            advanceUntilIdle()

            val returning = state.value
            assertEquals(emptyList<Bookmark>(), returning.bookmarks)
            assertFalse(returning.hasDownloadedAudio)
        }

    @Test
    fun `a book never opened, read before its page opened, starts on the catalog's copy with its details loading`() =
        runTest {
            val refresh = mockk<RefreshAudiobookDetailUseCase>()
            coEvery { refresh(any(), any()) } coAnswers { awaitCancellation() }
            val harness =
                createHarness(session = session, refreshAudiobookDetail = refresh, readFirst = true, cached = false, summary = book)
            val first = harness.viewModel.uiState.value
            assertEquals(book, first.audiobook)
            assertEquals(DetailsState.LOADING, first.details)
            assertFalse(first.loadFailed)
        }

    @Test
    fun `with the server out of reach, a book never opened says on its first frame that its details can't come`() =
        runTest {
            val harness =
                createHarness(
                    readFirst = true,
                    cached = false,
                    summary = book,
                    reachability = FakeServerReachability(unreachable = true),
                )
            val first = harness.viewModel.uiState.value
            assertEquals(book, first.audiobook)
            assertEquals(DetailsState.UNAVAILABLE, first.details)
            assertFalse(first.loadFailed)
        }

    @Test
    fun `offline, a book never opened opens on its place, says its details can't come yet, and asks nothing`() =
        runTest {
            val refresh = mockk<RefreshAudiobookDetailUseCase>()
            val place = PlaybackProgress(120.0, 300.0, isFinished = false, lastUpdateMillis = 10L)
            val harness =
                createHarness(
                    session = session,
                    refreshAudiobookDetail = refresh,
                    readFirst = true,
                    cached = false,
                    summary = book,
                    deviceProgress = place,
                    availability = MutableStateFlow(CatalogAvailability(isOnline = false)),
                )
            val first = harness.viewModel.uiState.value
            assertEquals(120.0, first.progressSeconds, 0.0)
            assertEquals(DetailsState.UNAVAILABLE, first.details)
            assertEquals(Offline.NO_CONNECTION, first.offline)
            assertFalse(first.canPlay)
            assertFalse(first.canDownload)
            harness.viewModel.uiState.test {
                assertEquals(DetailsState.UNAVAILABLE, awaitItem().details)
                cancelAndIgnoreRemainingEvents()
            }
            coVerify(exactly = 0) { refresh(any(), any()) }
            assertEquals(emptyList<String>(), harness.catalog.fetchedProgressBooks)
        }

    @Test
    fun `offline, a book never opened can be marked finished from its catalog length`() =
        runTest(dispatcher) {
            val harness =
                createHarness(
                    readFirst = true,
                    summary = book,
                    cached = false,
                    availability = MutableStateFlow(CatalogAvailability(isOnline = false)),
                )
            val viewModel = harness.viewModel

            assertEquals(300.0, viewModel.uiState.value.totalSeconds, 0.0)
            viewModel.markFinished()
            advanceUntilIdle()

            coVerify { harness.setBookPosition("lib-1", "book-1", 300.0, 300.0, NOW_MILLIS, false, SIGN_IN) }
        }

    @Test
    fun `offline, Play waits for the server unless some of the book is downloaded, and downloads wait for it`() =
        runTest {
            val offline = MutableStateFlow(CatalogAvailability(isOnline = false, isOfflineMode = true))
            val nothing = createHarness(readFirst = true, summary = book, availability = offline)
            nothing.viewModel.uiState.test {
                val state = awaitItem()
                assertEquals(Offline.OFFLINE_MODE, state.offline)
                assertFalse(state.canPlay)
                nothing.viewModel.playBook()
                nothing.viewModel.downloadBook()
                nothing.viewModel.onChapterDownload(ChapterDownloadAction.Download(0))
                cancelAndIgnoreRemainingEvents()
            }
            verify(exactly = 0) { nothing.playbackConnection.playAudiobook(any(), any()) }
            coVerify(exactly = 0) { nothing.downloadBook(any(), any(), any(), any()) }
            coVerify(exactly = 0) { nothing.downloadChapter(any(), any(), any()) }
            val part =
                createHarness(
                    readFirst = true,
                    summary = book,
                    availability = offline,
                    downloads = listOf(download(0, DownloadStatus.COMPLETED, 10L, 10L)),
                )
            part.viewModel.uiState.test {
                val state = awaitItem()
                assertTrue(state.hasDownloadedAudio)
                assertTrue(state.canPlay)
                assertFalse(state.canDownload)
                part.viewModel.playBook()
                cancelAndIgnoreRemainingEvents()
            }
            verify(exactly = 1) { part.playbackConnection.playAudiobook(any(), any()) }
        }

    @Test
    fun `missing details retry when the server answers again without a second request in flight`() =
        runTest(dispatcher) {
            val back = MutableSharedFlow<Unit>()
            val reachability =
                object : ServerReachability {
                    override val backInReach = back

                    override fun isUnreachable() = false
                }
            val refresh = mockk<RefreshAudiobookDetailUseCase>()
            val attempts = mutableListOf<Boolean>()
            val answer = CompletableDeferred<DomainResult<Unit>>()
            val details = MutableStateFlow<AudiobookDetail?>(null)
            coEvery { refresh(any(), any()) } coAnswers {
                attempts += AskedByUser.isCurrent()
                if (attempts.size == 1) DomainResult.Failure(CatalogError.NETWORK) else answer.await()
            }
            val harness =
                createHarness(
                    session = session,
                    refreshAudiobookDetail = refresh,
                    summary = book,
                    detailUpdates = details,
                    reachability = reachability,
                    availability = MutableStateFlow(CatalogAvailability(isOnline = true)),
                )
            harness.viewModel.uiState.test {
                awaitSatisfying { it.details == DetailsState.UNAVAILABLE }
                back.emit(Unit)
                assertEquals(listOf(false, false), attempts)
                awaitSatisfying { it.details == DetailsState.LOADING }
                back.emit(Unit)
                assertEquals(listOf(false, false), attempts)
                answer.complete(DomainResult.Success(Unit))
                advanceUntilIdle()
                assertEquals(listOf(false, false), attempts)
                details.value = AudiobookDetail(book, null, chapters, tracks, 0L)
                awaitSatisfying { it.details == DetailsState.LOADED }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `headers from a stalled details response can trigger only one follow-up`() =
        runTest(dispatcher) {
            val back = MutableSharedFlow<Unit>()
            var unreachable = true
            val reachability =
                object : ServerReachability {
                    override val backInReach = back

                    override fun isUnreachable() = unreachable
                }
            val refresh = mockk<RefreshAudiobookDetailUseCase>()
            val details = MutableStateFlow<AudiobookDetail?>(null)
            var attempts = 0
            var stalls = true
            coEvery { refresh(any(), any()) } coAnswers {
                attempts++
                if (stalls && attempts <= 3) {
                    unreachable = false
                    back.emit(Unit)
                    delay(1_000)
                    unreachable = true
                    DomainResult.Failure(CatalogError.NETWORK)
                } else {
                    details.value = AudiobookDetail(book, null, chapters, tracks, 0L)
                    DomainResult.Success(Unit)
                }
            }
            val page =
                createHarness(
                    session = session,
                    refreshAudiobookDetail = refresh,
                    summary = book,
                    detailUpdates = details,
                    reachability = reachability,
                ).viewModel
            advanceUntilIdle()
            assertEquals(2, attempts)
            assertEquals(DetailsState.UNAVAILABLE, page.uiState.value.details)

            stalls = false
            unreachable = false
            back.emit(Unit)
            advanceUntilIdle()
            assertEquals(3, attempts)
            assertEquals(DetailsState.LOADED, page.uiState.value.details)
        }

    @Test
    fun `a failed edition refresh retries on server recovery and Mark finished uses the new length`() =
        runTest(dispatcher) {
            val firstEdition = book.copy(updatedAtMillis = 1L)
            val nextEdition = book.copy(title = "New Edition", updatedAtMillis = 2L, durationInSeconds = 420L)
            val oldDetail = AudiobookDetail(firstEdition, "First edition", chapters, tracks, 0L, updatedAtMillis = 1L)
            val nextChapters = listOf(AudiobookChapter(title = "New chapter", startInSeconds = 0, endInSeconds = 450))
            val nextDetail =
                oldDetail.copy(
                    audiobook = nextEdition.copy(durationInSeconds = 450L),
                    description = "Second edition",
                    chapters = nextChapters,
                    updatedAtMillis = 2L,
                )
            val catalog = MutableStateFlow<Audiobook?>(firstEdition)
            val details = MutableStateFlow<AudiobookDetail?>(oldDetail)
            val back = MutableSharedFlow<Unit>()
            val reachability =
                object : ServerReachability {
                    override val backInReach = back

                    override fun isUnreachable() = false
                }
            val refresh = mockk<RefreshAudiobookDetailUseCase>()
            val recovery = CompletableDeferred<Unit>()
            var attempts = 0
            coEvery { refresh(any(), any()) } coAnswers {
                when (++attempts) {
                    1 -> {
                        DomainResult.Success(Unit)
                    }

                    2 -> {
                        DomainResult.Failure(CatalogError.NETWORK)
                    }

                    else -> {
                        recovery.await()
                        details.value = nextDetail
                        DomainResult.Success(Unit)
                    }
                }
            }
            val harness =
                createHarness(
                    session = session,
                    refreshAudiobookDetail = refresh,
                    readFirst = true,
                    summary = firstEdition,
                    catalogUpdates = catalog,
                    detailUpdates = details,
                    reachability = reachability,
                )
            val page = harness.viewModel
            catalog.value = nextEdition
            advanceUntilIdle()
            assertEquals(2, attempts)
            assertEquals(
                "New Edition",
                page.uiState.value.audiobook
                    ?.title,
            )
            assertEquals(DetailsState.LOADED, page.uiState.value.details)
            assertEquals(chapters, page.uiState.value.chapters)
            assertEquals(300.0, page.uiState.value.totalSeconds, 0.0)

            back.emit(Unit)
            advanceUntilIdle()
            assertEquals(3, attempts)
            assertEquals("First edition", page.uiState.value.info.description)
            recovery.complete(Unit)
            advanceUntilIdle()
            assertEquals(nextChapters, page.uiState.value.chapters)
            assertEquals(450.0, page.uiState.value.totalSeconds, 0.0)
            page.markFinished()
            advanceUntilIdle()
            coVerify { harness.setBookPosition("lib-1", "book-1", 450.0, 450.0, NOW_MILLIS, false, SIGN_IN) }
        }

    @Test
    fun `reconnecting during a load retries after that request fails`() =
        runTest(dispatcher) {
            val availability = MutableStateFlow(CatalogAvailability(isOnline = true))
            val firstAnswer = CompletableDeferred<DomainResult<Unit>>()
            val details = MutableStateFlow<AudiobookDetail?>(null)
            val refresh = mockk<RefreshAudiobookDetailUseCase>()
            var attempts = 0
            coEvery { refresh(any(), any()) } coAnswers {
                if (++attempts == 1) {
                    firstAnswer.await()
                } else {
                    details.value = AudiobookDetail(book, null, chapters, tracks, 0L)
                    DomainResult.Success(Unit)
                }
            }
            val page =
                createHarness(
                    session = session,
                    refreshAudiobookDetail = refresh,
                    summary = book,
                    detailUpdates = details,
                    availability = availability,
                ).viewModel
            assertEquals(1, attempts)
            availability.value = CatalogAvailability(isOnline = false)
            assertEquals(Offline.NO_CONNECTION, page.uiState.value.offline)
            availability.value = CatalogAvailability(isOnline = true)
            assertNull(page.uiState.value.offline)
            assertEquals(1, attempts)

            firstAnswer.complete(DomainResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE))
            advanceUntilIdle()
            assertEquals(2, attempts)
            assertEquals(DetailsState.LOADED, page.uiState.value.details)
            assertEquals(chapters, page.uiState.value.chapters)
        }

    @Test
    fun `back online, the details missing load by themselves, shown loading meanwhile`() =
        runTest {
            val refresh = mockk<RefreshAudiobookDetailUseCase>()
            coEvery { refresh(any(), any()) } coAnswers { awaitCancellation() }
            val availability = MutableStateFlow(CatalogAvailability(isOnline = false))
            val harness =
                createHarness(
                    session = session,
                    refreshAudiobookDetail = refresh,
                    readFirst = true,
                    cached = false,
                    summary = book,
                    availability = availability,
                )
            harness.viewModel.uiState.test {
                assertEquals(DetailsState.UNAVAILABLE, awaitItem().details)
                availability.value = CatalogAvailability(isOnline = true)
                val back = awaitSatisfying { it.offline == null }
                assertEquals(DetailsState.LOADING, back.details)
                cancelAndIgnoreRemainingEvents()
            }
            coVerify(exactly = 1) { refresh(any(), any()) }
        }

    @Test
    fun `with offline mode turned off, the details missing load by themselves, and the server out of reach says so`() =
        runTest {
            val refresh = mockk<RefreshAudiobookDetailUseCase>()
            coEvery { refresh(any(), any()) } coAnswers { awaitCancellation() }
            val availability = MutableStateFlow(CatalogAvailability(isOnline = false, isOfflineMode = true))
            val harness =
                createHarness(
                    session = session,
                    refreshAudiobookDetail = refresh,
                    readFirst = true,
                    cached = false,
                    summary = book,
                    reachability = FakeServerReachability(unreachable = true),
                    availability = availability,
                )
            harness.viewModel.uiState.test {
                assertEquals(Offline.OFFLINE_MODE, awaitItem().offline)
                availability.value = CatalogAvailability(isOnline = true)
                // as when it first opened online: the server out of reach, it says so at once, and asks anyway
                val back = awaitSatisfying { it.offline == null && it.details != DetailsState.LOADING }
                assertEquals(DetailsState.UNAVAILABLE, back.details)
                cancelAndIgnoreRemainingEvents()
            }
            coVerify(exactly = 1) { refresh(any(), any()) }
        }

    @Test
    fun `back online with the details on the device, nothing is asked again`() =
        runTest {
            val refresh = mockk<RefreshAudiobookDetailUseCase>()
            val availability = MutableStateFlow(CatalogAvailability(isOnline = false))
            val harness =
                createHarness(
                    session = session,
                    refreshAudiobookDetail = refresh,
                    readFirst = true,
                    summary = book,
                    availability = availability,
                )
            harness.viewModel.uiState.test {
                assertEquals(DetailsState.LOADED, awaitItem().details)
                availability.value = CatalogAvailability(isOnline = true)
                awaitSatisfying { it.offline == null }
                cancelAndIgnoreRemainingEvents()
            }
            coVerify(exactly = 0) { refresh(any(), any()) }
        }

    @Test
    fun `a finished book opens finished, with when it was`() =
        runTest {
            val finished = PlaybackProgress(300.0, 300.0, isFinished = true, lastUpdateMillis = 10L, finishedAtMillis = 9L)
            val harness = createHarness(readFirst = true, summary = book, deviceProgress = finished)
            val first = harness.viewModel.uiState.value
            assertTrue(first.isFinished)
            assertEquals(9L, first.finishedAtMillis)
            assertFalse(first.hasProgress)
        }

    @Test
    fun `a page opened for a book the device doesn't have starts loading`() =
        runTest {
            val refresh = mockk<RefreshAudiobookDetailUseCase>()
            coEvery { refresh(any(), any()) } coAnswers { awaitCancellation() }
            val harness = createHarness(session = session, refreshAudiobookDetail = refresh, cached = false)
            val first = harness.viewModel.uiState.value
            assertNull(first.audiobook)
            assertFalse(first.loadFailed)
        }

    @Test
    fun `a cached book shows even when the refresh fails`() =
        runTest {
            val refresh = mockk<RefreshAudiobookDetailUseCase>()
            coEvery { refresh(any(), any()) } returns DomainResult.Failure(CatalogError.NETWORK)
            val harness = createHarness(session = session, refreshAudiobookDetail = refresh)
            harness.viewModel.uiState.test {
                val loaded = awaitSatisfying { it.audiobook != null }
                assertEquals(false, loaded.loadFailed)
                cancelAndIgnoreRemainingEvents()
            }
        }

    private fun signedOutRefresh(): RefreshAudiobookDetailUseCase {
        val refresh = mockk<RefreshAudiobookDetailUseCase>()
        coEvery { refresh(any(), any()) } returns DomainResult.Failure(CatalogError.AUTH)
        return refresh
    }

    private fun succeedingRefresh(): RefreshAudiobookDetailUseCase {
        val refresh = mockk<RefreshAudiobookDetailUseCase>()
        coEvery { refresh(any(), any()) } returns DomainResult.Success(Unit)
        return refresh
    }

    @Test
    fun `continue listening resumes the playing book instead of pausing it`() =
        runTest {
            val harness = createHarness(playback = PlaybackState(audiobook = book, status = PlaybackStatus.PLAYING))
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
            val harness = createHarness(deviceProgress = place(150.0))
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
                awaitSatisfying { it.pendingPlayFrom == PlayFrom.Chapter("book-1", chapters[2], index = 2) }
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
                awaitSatisfying { it.pendingPlayFrom == PlayFrom.Chapter("book-1", chapters[0], index = 0) }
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
                awaitSatisfying { it.pendingPlayFrom == PlayFrom.Chapter("book-1", chapters[2], index = 2) }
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
                awaitSatisfying { it.pendingPlayFrom == PlayFrom.Chapter("book-1", chapters[0], index = 0) }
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
                            status = PlaybackStatus.PLAYING,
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
                coVerify { harness.downloadChapter("lib-1", "book-1", 1) }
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
                awaitSatisfying { it.pendingDelete == null }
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
            assertEquals(
                UiText.Resource(R.string.book_details_marked_finished),
                harness.snackbar.messages
                    .first()
                    .text,
            )
        }

    @Test
    fun `a record older than Mark finished, landing after it, can't undo it`() =
        runTest {
            val harness = createHarness(session = session, refreshAudiobookDetail = succeedingRefresh())
            harness.viewModel.uiState.test {
                awaitSatisfying { it.audiobook != null && it.totalSeconds > 0 }
                harness.viewModel.markFinished()
                awaitSatisfying { it.isFinished }
                // a fetch sent before the change keeps the server's record on the device as it comes back
                harness.catalog.deviceProgress.value = mapOf("book-1" to PlaybackProgress(120.0, 300.0, false, lastUpdateMillis = 1L))
                advanceUntilIdle()
                assertTrue(harness.viewModel.uiState.value.isFinished)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `a record older than a change still saving can't undo it`() =
        runTest {
            val setBookPosition = mockk<SetBookPositionUseCase>()
            coEvery { setBookPosition(any(), any(), any(), any(), any(), any(), any()) } coAnswers { awaitCancellation() }
            val harness = createHarness(session = session, refreshAudiobookDetail = succeedingRefresh(), setBookPosition = setBookPosition)
            harness.viewModel.uiState.test {
                awaitSatisfying { it.audiobook != null && it.totalSeconds > 0 }
                harness.viewModel.markFinished()
                awaitSatisfying { it.isFinished }
                harness.catalog.deviceProgress.value =
                    mapOf("book-1" to PlaybackProgress(120.0, 300.0, false, lastUpdateMillis = NOW_MILLIS - 60_000L))
                advanceUntilIdle()
                assertTrue(harness.viewModel.uiState.value.isFinished)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `a place saved after the change, on another device, still shows when it comes back`() =
        runTest {
            val setBookPosition = mockk<SetBookPositionUseCase>()
            coEvery { setBookPosition(any(), any(), any(), any(), any(), any(), any()) } coAnswers { awaitCancellation() }
            val harness = createHarness(session = session, refreshAudiobookDetail = succeedingRefresh(), setBookPosition = setBookPosition)
            harness.viewModel.uiState.test {
                awaitSatisfying { it.audiobook != null && it.totalSeconds > 0 }
                harness.viewModel.markFinished()
                awaitSatisfying { it.isFinished }
                harness.catalog.deviceProgress.value =
                    mapOf("book-1" to PlaybackProgress(200.0, 300.0, false, lastUpdateMillis = NOW_MILLIS + 60_000L))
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
                    playback = PlaybackState(audiobook = book, status = PlaybackStatus.PLAYING, currentBookPositionSeconds = 150.0),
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
                    deviceProgress = place(50.0),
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

    /** The snackbars shown so far; the app's host shows only the last of them. */
    private suspend fun shownMessages(snackbar: SnackbarController): List<SnackbarMessage> {
        var shown = emptyList<SnackbarMessage>()
        snackbar.messages.test {
            shown = cancelAndConsumeRemainingEvents().filterIsInstance<Event.Item<SnackbarMessage>>().map { it.value }
        }
        return shown
    }

    @Test
    fun `a double Mark finished saves once, and the Undo on screen puts back the place from before it`() =
        runTest {
            val harness = createHarness(deviceProgress = place(150.0))
            harness.viewModel.uiState.test {
                awaitSatisfying { it.audiobook != null && it.totalSeconds > 0 && it.progressSeconds == 150.0 }
                harness.viewModel.markFinished()
                harness.viewModel.markFinished()
                awaitSatisfying { it.isFinished }
                coVerify(exactly = 1) { harness.setBookPosition(any(), any(), any(), any(), any(), any(), any()) }
                shownMessages(harness.snackbar).last().action!!.onAction()
                val restored = awaitSatisfying { !it.isFinished }
                assertEquals(150.0, restored.progressSeconds, 0.0)
                coVerify { harness.setBookPosition("lib-1", "book-1", 150.0, 300.0, null, true, SIGN_IN) }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `a second tap that lands on the Mark not finished the button turned into changes nothing`() =
        runTest {
            val harness = createHarness(deviceProgress = place(150.0))
            harness.viewModel.uiState.test {
                awaitSatisfying { it.audiobook != null && it.totalSeconds > 0 && it.progressSeconds == 150.0 }
                harness.viewModel.markFinished()
                awaitSatisfying { it.isFinished }
                advanceTimeBy(100L)
                harness.viewModel.resetProgress()
                assertTrue(harness.viewModel.uiState.value.isFinished)
                coVerify(exactly = 1) { harness.setBookPosition(any(), any(), any(), any(), any(), any(), any()) }
                // so the Undo on screen is still Mark finished's, back to where the book was
                val shown = shownMessages(harness.snackbar).last()
                assertEquals(UiText.Resource(R.string.book_details_marked_finished), shown.text)
                shown.action!!.onAction()
                assertEquals(150.0, awaitSatisfying { !it.isFinished }.progressSeconds, 0.0)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `while a change saves, the next one is ignored and the buttons wait, until a moment after it's saved`() =
        runTest {
            val saved = CompletableDeferred<Unit>()
            val setBookPosition = mockk<SetBookPositionUseCase>()
            coEvery { setBookPosition(any(), any(), any(), any(), any(), any(), any()) } coAnswers {
                saved.await()
                ProgressSaveResult.SAVED
            }
            val harness =
                createHarness(deviceProgress = place(150.0), setBookPosition = setBookPosition)
            harness.viewModel.uiState.test {
                awaitSatisfying { it.audiobook != null && it.totalSeconds > 0 && it.progressSeconds == 150.0 }
                harness.viewModel.markFinished()
                assertTrue(awaitSatisfying { it.isFinished }.isChangingPlace)
                harness.viewModel.resetProgress()
                coVerify(exactly = 1) { setBookPosition(any(), any(), any(), any(), any(), any(), any()) }
                saved.complete(Unit)
                advanceTimeBy(InFlightActions.SETTLE_MILLIS - 1)
                assertTrue(harness.viewModel.uiState.value.isChangingPlace)
                advanceUntilIdle()
                awaitSatisfying { !it.isChangingPlace }
                harness.viewModel.resetProgress()
                awaitSatisfying { !it.isFinished }
                coVerify { setBookPosition("lib-1", "book-1", 0.0, 300.0, null, false, SIGN_IN) }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `Mark finished on a finished book, or Reset with nothing to reset, saves nothing`() =
        runTest {
            val finished =
                createHarness(
                    session = session,
                    refreshAudiobookDetail = succeedingRefresh(),
                    serverProgress = PlaybackProgress(300.0, 300.0, isFinished = true, lastUpdateMillis = 5L),
                )
            finished.viewModel.uiState.test {
                awaitSatisfying { it.audiobook != null && it.isFinished }
                finished.viewModel.markFinished()
                cancelAndIgnoreRemainingEvents()
            }
            val unstarted = createHarness()
            unstarted.viewModel.uiState.test {
                awaitSatisfying { it.audiobook != null && it.totalSeconds > 0 }
                unstarted.viewModel.resetProgress()
                cancelAndIgnoreRemainingEvents()
            }
            coVerify(exactly = 0) { finished.setBookPosition(any(), any(), any(), any(), any(), any(), any()) }
            coVerify(exactly = 0) { unstarted.setBookPosition(any(), any(), any(), any(), any(), any(), any()) }
        }

    @Test
    fun `two taps on a delete's confirm delete once, and the dialog shows the delete until it's done`() =
        runTest {
            val deleted = CompletableDeferred<Unit>()
            val harness = createHarness(downloads = listOf(download(0, DownloadStatus.COMPLETED, 60, 60)))
            coEvery { harness.deleteBookDownload(any()) } coAnswers { deleted.await() }
            harness.viewModel.uiState.test {
                awaitSatisfying { it.audiobook != null && it.bookDownload.downloadedBytes == 60L }
                harness.viewModel.requestDeleteBook()
                awaitSatisfying { it.pendingDelete != null }
                harness.viewModel.confirmDelete()
                harness.viewModel.confirmDelete()
                assertEquals(DeleteDownloadTarget.Book("Dune", 60L), awaitSatisfying { it.isDeletingDownload }.pendingDelete)
                deleted.complete(Unit)
                awaitSatisfying { it.pendingDelete == null && !it.isDeletingDownload }
                coVerify(exactly = 1) { harness.deleteBookDownload("book-1") }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `leaving Book Details while the book's download is deleting still deletes it`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            var deleted = false
            val harness = createHarness(downloads = listOf(download(0, DownloadStatus.COMPLETED, 60, 60)))
            coEvery { harness.deleteBookDownload("book-1") } coAnswers {
                gate.await()
                deleted = true
            }
            harness.viewModel.uiState.test {
                awaitSatisfying { it.audiobook != null && it.bookDownload.downloadedBytes == 60L }
                harness.viewModel.requestDeleteBook()
                awaitSatisfying { it.pendingDelete != null }
                harness.viewModel.confirmDelete()
                awaitSatisfying { it.isDeletingDownload }
                cancelAndIgnoreRemainingEvents()
            }
            harness.viewModel.viewModelScope.cancel() // Back: the page is gone, its delete isn't
            gate.complete(Unit)
            assertTrue(deleted)
        }

    @Test
    fun `leaving Book Details while a chapter's download is deleting still deletes it`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            var deleted = false
            val harness =
                createHarness(
                    downloads =
                        listOf(
                            download(0, DownloadStatus.COMPLETED, 60, 60),
                            download(1, DownloadStatus.COMPLETED, 60, 60),
                        ),
                )
            coEvery { harness.deleteChapterDownload("lib-1", "book-1", 0) } coAnswers {
                gate.await()
                deleted = true
                DeleteChapterDownloadResult.Deleted(2)
            }
            harness.viewModel.uiState.test {
                awaitSatisfying { it.audiobook != null && it.chapterDownloads.any { s -> s.downloadedBytes > 0 } }
                harness.viewModel.onChapterDownload(ChapterDownloadAction.Delete(0))
                awaitSatisfying { it.pendingDelete != null }
                harness.viewModel.confirmDelete()
                awaitSatisfying { it.isDeletingDownload }
                cancelAndIgnoreRemainingEvents()
            }
            harness.viewModel.viewModelScope.cancel()
            gate.complete(Unit)
            assertTrue(deleted)
        }

    @Test
    fun `a second tap on Download, or on the Cancel it turns into, does nothing until a moment after`() =
        runTest {
            val harness = createHarness()
            harness.viewModel.uiState.test {
                awaitSatisfying { it.audiobook != null }
                harness.viewModel.downloadBook()
                harness.viewModel.downloadBook()
                harness.viewModel.cancelBookDownload()
                coVerify(exactly = 1) { harness.downloadBook(any(), any(), any(), any()) }
                coVerify(exactly = 0) { harness.cancelBookDownload(any()) }
                advanceUntilIdle()
                harness.viewModel.cancelBookDownload()
                coVerify(exactly = 1) { harness.cancelBookDownload("book-1") }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `a download or a cancel the device can't write down, as on a full disk, says so, and the page stays`() =
        runTest {
            val harness = createHarness()
            coEvery { harness.downloadBook(any(), any(), any(), any()) } throws IllegalStateException("database or disk is full")
            coEvery { harness.cancelBookDownload(any()) } throws IllegalStateException("database or disk is full")
            harness.viewModel.downloadBook()
            advanceUntilIdle()
            harness.viewModel.cancelBookDownload()
            advanceUntilIdle()
            harness.snackbar.messages.test {
                assertEquals(SnackbarMessage(UiText.Resource(R.string.downloads_status_failed), SnackbarType.ERROR), awaitItem())
                assertEquals(SnackbarMessage(UiText.Resource(R.string.error_unknown), SnackbarType.ERROR), awaitItem())
            }
            assertNotNull(harness.viewModel.uiState.value.audiobook)
        }

    @Test
    fun `a delete that fails closes its dialog and says so, a chapter's where the chapters are`() =
        runTest {
            val harness = createHarness(downloads = listOf(download(0, DownloadStatus.COMPLETED, 60, 60)))
            coEvery { harness.deleteBookDownload(any()) } throws IllegalStateException("database or disk is full")
            coEvery { harness.deleteChapterDownload(any(), any(), any()) } throws IllegalStateException("database or disk is full")
            val failure = SnackbarMessage(UiText.Plural(R.plurals.downloads_delete_failed, 1), SnackbarType.ERROR)
            advanceUntilIdle()
            harness.viewModel.requestDeleteBook()
            harness.viewModel.confirmDelete()
            advanceUntilIdle()
            assertNull(harness.viewModel.uiState.value.pendingDelete)
            harness.snackbar.messages.test { assertEquals(failure, awaitItem()) }
            harness.viewModel.onChapterDownload(ChapterDownloadAction.Delete(0))
            harness.viewModel.confirmDelete()
            advanceUntilIdle()
            assertNull(harness.viewModel.uiState.value.pendingDelete)
            harness.viewModel.chapterDownloadMessages.test { assertEquals(failure, awaitItem()) }
        }

    @Test
    fun `a chapter's download button ignores a second tap, while another chapter's still acts`() =
        runTest {
            val harness = createHarness()
            harness.viewModel.uiState.test {
                awaitSatisfying { it.audiobook != null && it.chapters.isNotEmpty() }
                harness.viewModel.onChapterDownload(ChapterDownloadAction.Download(1))
                harness.viewModel.onChapterDownload(ChapterDownloadAction.Cancel(1))
                harness.viewModel.onChapterDownload(ChapterDownloadAction.Download(2))
                coVerify(exactly = 1) { harness.downloadChapter("lib-1", "book-1", 1) }
                coVerify(exactly = 0) { harness.cancelChapterDownload(any(), any(), any()) }
                coVerify(exactly = 1) { harness.downloadChapter("lib-1", "book-1", 2) }
                cancelAndIgnoreRemainingEvents()
            }
        }

    private companion object {
        const val NOW_MILLIS = 1_795_000_000_000L
        const val SIGN_IN = "sign-in-1"
    }
}
