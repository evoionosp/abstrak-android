package org.evoionosp.abstrak.presentation.settings
import app.cash.turbine.test
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.evoionosp.abstrak.domain.settings.AppIcon
import org.evoionosp.abstrak.domain.settings.AppIconPalette
import org.evoionosp.abstrak.domain.settings.AppIconVariant
import org.evoionosp.abstrak.domain.settings.AppSettings
import org.evoionosp.abstrak.domain.testing.FakeAppSettingsStore
import org.evoionosp.abstrak.presentation.designsystem.theme.ColorPalette
import org.evoionosp.abstrak.presentation.designsystem.theme.ContrastLevel
import org.evoionosp.abstrak.presentation.ui.settings.AppSettingsSnapshot
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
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
    private fun TestScope.settingsViewModel(store: FakeAppSettingsStore) =
        SettingsViewModel(store, AppSettingsSnapshot(store, backgroundScope))

    @Test
    fun `the stored moonless night choice reaches the ui state`() =
        runTest(dispatcher) {
            val viewModel = settingsViewModel(FakeAppSettingsStore(AppSettings(useMoonlessNight = true)))
            viewModel.uiState.test {
                assertEquals(false, awaitItem().useMoonlessNight)
                assertEquals(true, awaitItem().useMoonlessNight)
            }
        }

    @Test
    fun `turning moonless night on saves it`() =
        runTest(dispatcher) {
            val store = FakeAppSettingsStore()
            val viewModel = settingsViewModel(store)
            viewModel.onAppearanceAction(AppearanceAction.MoonlessNightChange(true))
            advanceUntilIdle()
            assertEquals(true, store.state.value.useMoonlessNight)
        }

    @Test
    fun `the stored now playing choices reach the ui state`() =
        runTest(dispatcher) {
            val viewModel =
                settingsViewModel(FakeAppSettingsStore(AppSettings(showNowPlayingBookProgress = true, useWavySeekBar = false)))
            viewModel.uiState.test {
                val defaults = awaitItem()
                assertEquals(false, defaults.showNowPlayingBookProgress)
                assertEquals(true, defaults.useWavySeekBar)
                val stored = awaitItem()
                assertEquals(true, stored.showNowPlayingBookProgress)
                assertEquals(false, stored.useWavySeekBar)
            }
        }

    @Test
    fun `the book progress bar and wavy seek bar switches save their choices`() =
        runTest(dispatcher) {
            val store = FakeAppSettingsStore()
            val viewModel = settingsViewModel(store)
            viewModel.onAppearanceAction(AppearanceAction.NowPlayingBookProgressChange(true))
            viewModel.onAppearanceAction(AppearanceAction.WavySeekBarChange(false))
            advanceUntilIdle()
            assertEquals(true, store.state.value.showNowPlayingBookProgress)
            assertEquals(false, store.state.value.useWavySeekBar)
        }

    @Test
    fun `the stored app icon reaches the ui state`() =
        runTest(dispatcher) {
            val viewModel = settingsViewModel(FakeAppSettingsStore(AppSettings(appIcon = AppIcon.FOREST_DARK)))
            viewModel.uiState.test {
                assertEquals(AppIcon.DEFAULT, awaitItem().appIcon)
                assertEquals(AppIcon.FOREST_DARK, awaitItem().appIcon)
            }
        }

    @Test
    fun `the stored palette and contrast reach the ui state, marked as loaded`() =
        runTest(dispatcher) {
            val viewModel = settingsViewModel(FakeAppSettingsStore(AppSettings(colorPalette = "FERN", contrastLevel = "HIGH")))
            viewModel.uiState.test {
                val defaults = awaitItem()
                assertEquals(ColorPalette.HYDRANGEA, defaults.colorPalette)
                assertEquals(false, defaults.isLoaded)
                val stored = awaitItem()
                assertEquals(ColorPalette.FERN, stored.colorPalette)
                assertEquals(ContrastLevel.HIGH, stored.contrastLevel)
                assertEquals(true, stored.isLoaded)
            }
        }

    @Test
    fun `picking a palette and a contrast level saves them`() =
        runTest(dispatcher) {
            val store = FakeAppSettingsStore()
            val viewModel = settingsViewModel(store)
            viewModel.onAppearanceAction(AppearanceAction.ColorPaletteChange(ColorPalette.FERN))
            viewModel.onAppearanceAction(AppearanceAction.ContrastLevelChange(ContrastLevel.MEDIUM))
            advanceUntilIdle()
            assertEquals("FERN", store.state.value.colorPalette)
            assertEquals("MEDIUM", store.state.value.contrastLevel)
        }

    @Test
    fun `switching the app icon to dark keeps its palette`() =
        runTest(dispatcher) {
            val store = FakeAppSettingsStore(AppSettings(appIcon = AppIcon.FOREST_LIGHT))
            settingsViewModel(store).onAppearanceAction(AppearanceAction.AppIconVariantChange(AppIconVariant.DARK))
            advanceUntilIdle()
            assertEquals(AppIcon.FOREST_DARK, store.state.value.appIcon)
        }

    @Test
    fun `picking an app icon palette keeps light or dark`() =
        runTest(dispatcher) {
            val store = FakeAppSettingsStore(AppSettings(appIcon = AppIcon.ISLAND_DARK))
            settingsViewModel(store).onAppearanceAction(AppearanceAction.AppIconPaletteChange(AppIconPalette.FOREST))
            advanceUntilIdle()
            assertEquals(AppIcon.FOREST_DARK, store.state.value.appIcon)
        }

    @Test
    fun `a variant and a palette picked together both stick`() =
        runTest(dispatcher) {
            val store = FakeAppSettingsStore()
            val viewModel = settingsViewModel(store)
            viewModel.onAppearanceAction(AppearanceAction.AppIconVariantChange(AppIconVariant.DARK))
            viewModel.onAppearanceAction(AppearanceAction.AppIconPaletteChange(AppIconPalette.FOREST))
            advanceUntilIdle()
            assertEquals(AppIcon.FOREST_DARK, store.state.value.appIcon)
        }
}
