package org.evoionosp.abstrak.presentation.settings
import app.cash.turbine.test
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.evoionosp.abstrak.domain.settings.AppSettings
import org.evoionosp.abstrak.domain.testing.FakeAppSettingsStore
import org.evoionosp.abstrak.presentation.ui.settings.AppSettingsSnapshot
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

    /** The page's view model, with the app's copy of [store]'s settings as the app keeps it. */
    private fun TestScope.nowPlayingSettingsViewModel(store: FakeAppSettingsStore) =
        NowPlayingSettingsViewModel(store, AppSettingsSnapshot(store, backgroundScope))

    @Test
    fun `the skip lengths load from the stored ones`() =
        runTest {
            val settings = FakeAppSettingsStore(AppSettings(skipBackwardSeconds = 10, skipForwardSeconds = 45))
            nowPlayingSettingsViewModel(settings).uiState.test {
                assertNull(awaitItem())
                assertEquals(NowPlayingSettingsUiState(skipBackwardSeconds = 10, skipForwardSeconds = 45), awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `the page's first state is the stored skip lengths, from the app's copy in memory`() =
        runTest {
            val store = FakeAppSettingsStore(AppSettings(skipBackwardSeconds = 10, skipForwardSeconds = 45))
            val snapshot = AppSettingsSnapshot(store, backgroundScope)
            // read once at startup, for the theme
            runCurrent()
            assertEquals(
                NowPlayingSettingsUiState(skipBackwardSeconds = 10, skipForwardSeconds = 45),
                NowPlayingSettingsViewModel(store, snapshot).uiState.value,
            )
        }

    @Test
    fun `by default it skips 15 seconds back and 30 forward`() =
        runTest {
            nowPlayingSettingsViewModel(FakeAppSettingsStore()).uiState.test {
                skipItems(1)
                assertEquals(NowPlayingSettingsUiState(skipBackwardSeconds = 15, skipForwardSeconds = 30), awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `each skip length change is saved`() =
        runTest {
            val settings = FakeAppSettingsStore()
            val viewModel = nowPlayingSettingsViewModel(settings)
            viewModel.onAction(NowPlayingSettingsAction.SkipBackwardChange(5))
            viewModel.onAction(NowPlayingSettingsAction.SkipForwardChange(45))
            advanceUntilIdle()
            val saved = settings.settings.first()
            assertEquals(5, saved.skipBackwardSeconds)
            assertEquals(45, saved.skipForwardSeconds)
        }

    @Test
    fun `by default the buttons outside the app jump the skip lengths, and a stored choice of chapters loads`() =
        runTest {
            nowPlayingSettingsViewModel(FakeAppSettingsStore()).uiState.test {
                skipItems(1)
                assertEquals(false, awaitItem()?.mediaButtonsSkipChapters)
                cancelAndIgnoreRemainingEvents()
            }
            nowPlayingSettingsViewModel(FakeAppSettingsStore(AppSettings(mediaButtonsSkipChapters = true))).uiState.test {
                skipItems(1)
                assertEquals(true, awaitItem()?.mediaButtonsSkipChapters)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `choosing chapters for the buttons outside the app is saved, and so is going back`() =
        runTest {
            val settings = FakeAppSettingsStore()
            val viewModel = nowPlayingSettingsViewModel(settings)
            viewModel.onAction(NowPlayingSettingsAction.SkipChaptersChange(true))
            advanceUntilIdle()
            assertEquals(true, settings.settings.first().mediaButtonsSkipChapters)
            viewModel.onAction(NowPlayingSettingsAction.SkipChaptersChange(false))
            advanceUntilIdle()
            assertEquals(false, settings.settings.first().mediaButtonsSkipChapters)
        }
}
