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
class PreferencesViewModelTest {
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
    fun `the inline settings load from the stored ones`() =
        runTest {
            val settings =
                FakeAppSettingsStore(
                    AppSettings(
                        searchAllLibraries = false,
                        showNowPlayingBookProgress = true,
                        useWavySeekBar = false,
                        skipBackwardSeconds = 10,
                        skipForwardSeconds = 45,
                    ),
                )
            PreferencesViewModel(settings).uiState.test {
                assertNull(awaitItem())
                assertEquals(
                    PreferencesUiState(
                        searchAllLibraries = false,
                        showNowPlayingBookProgress = true,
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
            PreferencesViewModel(FakeAppSettingsStore()).uiState.test {
                skipItems(1)
                assertEquals(PreferencesUiState(), awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(
                PreferencesUiState(
                    searchAllLibraries = true,
                    showNowPlayingBookProgress = false,
                    useWavySeekBar = true,
                    skipBackwardSeconds = 15,
                    skipForwardSeconds = 30,
                ),
                PreferencesUiState(),
            )
        }

    @Test
    fun `each setting change is saved`() =
        runTest {
            val settings = FakeAppSettingsStore()
            val viewModel = PreferencesViewModel(settings)
            viewModel.onAction(PreferencesAction.SearchAllLibrariesChange(false))
            viewModel.onAction(PreferencesAction.NowPlayingBookProgressChange(true))
            viewModel.onAction(PreferencesAction.WavySeekBarChange(false))
            viewModel.onAction(PreferencesAction.SkipBackwardChange(5))
            viewModel.onAction(PreferencesAction.SkipForwardChange(45))
            advanceUntilIdle()
            val saved = settings.settings.first()
            assertEquals(false, saved.searchAllLibraries)
            assertEquals(true, saved.showNowPlayingBookProgress)
            assertEquals(false, saved.useWavySeekBar)
            assertEquals(5, saved.skipBackwardSeconds)
            assertEquals(45, saved.skipForwardSeconds)
        }

    @Test
    fun `opening a page changes no setting`() =
        runTest {
            val settings = FakeAppSettingsStore()
            val viewModel = PreferencesViewModel(settings)
            viewModel.onAction(PreferencesAction.OpenAppearance)
            viewModel.onAction(PreferencesAction.OpenServerConnection)
            viewModel.onAction(PreferencesAction.OpenStorageDownloads)
            advanceUntilIdle()
            assertEquals(AppSettings(), settings.settings.first())
        }
}
