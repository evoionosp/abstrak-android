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
    fun `the skip lengths load from the stored ones`() =
        runTest {
            val settings = FakeAppSettingsStore(AppSettings(skipBackwardSeconds = 10, skipForwardSeconds = 45))
            NowPlayingSettingsViewModel(settings).uiState.test {
                assertNull(awaitItem())
                assertEquals(NowPlayingSettingsUiState(skipBackwardSeconds = 10, skipForwardSeconds = 45), awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `by default it skips 15 seconds back and 30 forward`() =
        runTest {
            NowPlayingSettingsViewModel(FakeAppSettingsStore()).uiState.test {
                skipItems(1)
                assertEquals(NowPlayingSettingsUiState(skipBackwardSeconds = 15, skipForwardSeconds = 30), awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `each skip length change is saved`() =
        runTest {
            val settings = FakeAppSettingsStore()
            val viewModel = NowPlayingSettingsViewModel(settings)
            viewModel.onAction(NowPlayingSettingsAction.SkipBackwardChange(5))
            viewModel.onAction(NowPlayingSettingsAction.SkipForwardChange(45))
            advanceUntilIdle()
            val saved = settings.settings.first()
            assertEquals(5, saved.skipBackwardSeconds)
            assertEquals(45, saved.skipForwardSeconds)
        }
}
