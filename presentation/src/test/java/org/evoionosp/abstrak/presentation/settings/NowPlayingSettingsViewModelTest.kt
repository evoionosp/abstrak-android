package org.evoionosp.abstrak.presentation.settings
import app.cash.turbine.test
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.evoionosp.abstrak.domain.settings.AppSettings
import org.evoionosp.abstrak.domain.testing.FakeAppSettingsStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NowPlayingSettingsViewModelTest {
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
    fun `the settings load from the stored ones`() =
        runTest {
            val settings =
                FakeAppSettingsStore(
                    AppSettings(
                        showNowPlayingBookProgress = true,
                        useWavySeekBar = false,
                        skipBackwardSeconds = 10,
                        skipForwardSeconds = 45,
                    ),
                )
            NowPlayingSettingsViewModel(settings).uiState.test {
                assertNull(awaitItem())
                assertEquals(
                    NowPlayingSettingsUiState(
                        showBookProgress = true,
                        useWavySeekBar = false,
                        skipBackwardSeconds = 10,
                        skipForwardSeconds = 45,
                    ),
                    awaitItem(),
                )
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `by default the book progress bar is off, the seek bar waves, and skips are 15 back and 30 forward`() =
        runTest {
            NowPlayingSettingsViewModel(FakeAppSettingsStore()).uiState.test {
                skipItems(1)
                assertEquals(
                    NowPlayingSettingsUiState(
                        showBookProgress = false,
                        useWavySeekBar = true,
                        skipBackwardSeconds = 15,
                        skipForwardSeconds = 30,
                    ),
                    awaitItem(),
                )
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `each change is saved`() =
        runTest {
            val settings = FakeAppSettingsStore()
            val viewModel = NowPlayingSettingsViewModel(settings)
            viewModel.onAction(NowPlayingSettingsAction.BookProgressChange(true))
            viewModel.onAction(NowPlayingSettingsAction.WavySeekBarChange(false))
            viewModel.onAction(NowPlayingSettingsAction.SkipBackwardChange(5))
            viewModel.onAction(NowPlayingSettingsAction.SkipForwardChange(45))
            advanceUntilIdle()
            val saved = settings.settings.first()
            assertEquals(true, saved.showNowPlayingBookProgress)
            assertEquals(false, saved.useWavySeekBar)
            assertEquals(5, saved.skipBackwardSeconds)
            assertEquals(45, saved.skipForwardSeconds)
        }
}
