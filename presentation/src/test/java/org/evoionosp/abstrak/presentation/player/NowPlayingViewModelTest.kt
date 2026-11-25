package org.evoionosp.abstrak.presentation.player
import app.cash.turbine.test
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookDetail
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveAudiobookDetailUseCase
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.settings.AppSettings
import org.evoionosp.abstrak.domain.settings.AppSettingsStore
import org.evoionosp.abstrak.domain.testing.FakeAppSettingsStore
import org.evoionosp.abstrak.playback.PlaybackConnection
import org.evoionosp.abstrak.playback.PlaybackFailure
import org.evoionosp.abstrak.playback.PlaybackNotice
import org.evoionosp.abstrak.playback.PlaybackState
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.snackbar.SnackbarType
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarMessage
import org.evoionosp.abstrak.presentation.ui.message.UiText
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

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
            val playback = MutableStateFlow(PlaybackState(isBuffering = true))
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
    fun `sleep duration exposes the persisted pick`() =
        runTest {
            val connection = mockk<PlaybackConnection>()
            every { connection.playbackState } returns MutableStateFlow(PlaybackState())
            val viewModel =
                viewModel(
                    connection,
                    appSettingsStore = FakeAppSettingsStore(AppSettings(sleepTimerMinutes = 45)),
                )
            viewModel.sleepTimerMinutes.test {
                assertEquals(AppSettings.DEFAULT_SLEEP_TIMER_MINUTES, awaitItem())
                assertEquals(45, awaitItem())
            }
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

    private fun viewModel(
        connection: PlaybackConnection,
        observe: ObserveAudiobookDetailUseCase = mockk(),
        appSettingsStore: AppSettingsStore = FakeAppSettingsStore(),
        notices: Flow<PlaybackNotice> = emptyFlow(),
        snackbar: SnackbarController = SnackbarController(),
    ): NowPlayingViewModel {
        val getValidSession = mockk<GetValidSessionUseCase>()
        coEvery { getValidSession() } returns null
        every { connection.notices } returns notices
        return NowPlayingViewModel(
            playbackConnection = connection,
            observeAudiobookDetail = observe,
            refreshAudiobookDetail = mockk(),
            getValidSessionUseCase = getValidSession,
            appSettingsStore = appSettingsStore,
            snackbar = snackbar,
        )
    }
}
