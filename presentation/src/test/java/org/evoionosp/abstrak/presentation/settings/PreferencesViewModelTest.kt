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
import org.junit.Assert.assertTrue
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

    /** The page's view model, with the app's copy of [store]'s settings as the app keeps it. */
    private fun TestScope.preferencesViewModel(store: FakeAppSettingsStore) =
        PreferencesViewModel(store, AppSettingsSnapshot(store, backgroundScope))

    @Test
    fun `search preference shows the stored value and toggling saves it`() =
        runTest {
            val settings = FakeAppSettingsStore(AppSettings(searchAllLibraries = false))
            val viewModel = preferencesViewModel(settings)
            viewModel.uiState.test {
                assertNull(awaitItem())
                assertEquals(PreferencesUiState(searchAllLibraries = false), awaitItem())
                viewModel.onAction(PreferencesAction.SearchAllLibrariesChange(true))
                assertEquals(PreferencesUiState(searchAllLibraries = true), awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            assertTrue(settings.settings.first().searchAllLibraries)
        }

    @Test
    fun `the page's first state is the stored setting, from the app's copy in memory`() =
        runTest {
            val store = FakeAppSettingsStore(AppSettings(searchAllLibraries = false))
            val snapshot = AppSettingsSnapshot(store, backgroundScope)
            // read once at startup, for the theme
            runCurrent()
            assertEquals(PreferencesUiState(searchAllLibraries = false), PreferencesViewModel(store, snapshot).uiState.value)
        }

    @Test
    fun `opening a page changes no setting`() =
        runTest {
            val settings = FakeAppSettingsStore()
            val viewModel = preferencesViewModel(settings)
            listOf(
                PreferencesAction.OpenAppearance,
                PreferencesAction.OpenNowPlaying,
                PreferencesAction.OpenServerConnection,
                PreferencesAction.OpenStorageDownloads,
            ).forEach(viewModel::onAction)
            advanceUntilIdle()
            assertEquals(AppSettings(), settings.settings.first())
        }
}
