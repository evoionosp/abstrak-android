package org.evoionosp.abstrak.presentation.settings

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.evoionosp.abstrak.domain.catalog.CatalogRefreshTracker
import org.evoionosp.abstrak.domain.catalog.usecase.ObserveHomeShelvesUseCase
import org.evoionosp.abstrak.domain.library.model.AudiobookLibrary
import org.evoionosp.abstrak.domain.library.model.SyncStatus
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.usecase.ObserveSessionUseCase
import org.evoionosp.abstrak.domain.testing.FakeAppSettingsStore
import org.evoionosp.abstrak.domain.testing.FakeAudiobookRepository
import org.evoionosp.abstrak.domain.testing.FakeConnectivityObserver
import org.evoionosp.abstrak.domain.testing.FakeLibraryRepository
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.domain.time.WallClock
import org.evoionosp.abstrak.presentation.ui.catalog.HomeShelvesSnapshot
import org.evoionosp.abstrak.presentation.ui.settings.AppSettingsSnapshot
import org.evoionosp.abstrak.presentation.ui.sync.SyncIndicator
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ProfileSheetViewModelTest {
    private val unconfined = UnconfinedTestDispatcher()
    private val background = CoroutineScope(SupervisorJob() + unconfined)
    private val shelf = AudiobookLibrary(id = "lib-1", name = "Shelf", isSelected = true)
    private val synced = SyncStatus.Success(lastSyncedAtMillis = 1_000L)
    private val sessions = FakeSessionStore(LoginSession("token", null, "user-1", "demo", "https://example.com", signInId = "sign-in-1"))
    private val audiobooks = FakeAudiobookRepository()
    private val settings = FakeAppSettingsStore()

    @Before
    fun setUp() {
        Dispatchers.setMain(unconfined)
        audiobooks.setSyncStatus("lib-1", synced)
    }

    @After
    fun tearDown() {
        background.cancel()
        Dispatchers.resetMain()
    }

    @Test
    fun `the sheet's first state has the account, the library's sync and offline mode`() {
        assertEquals(
            ProfileSheetUiState(
                account = ProfileUiState(username = "demo", serverUrl = "https://example.com"),
                syncIndicator = SyncIndicator.Known(synced),
                isOfflineMode = false,
            ),
            viewModel().uiState.value,
        )
    }

    @Test
    fun `the offline mode switch is saved and shows`() {
        val viewModel = viewModel()
        viewModel.setOfflineMode(true)
        assertTrue(settings.state.value.useOfflineMode)
        assertTrue(viewModel.uiState.value.isOfflineMode)
    }

    @Test
    fun `signed out, there's no account and no sync to speak of`() {
        val viewModel = viewModel()
        runBlocking { sessions.clearSession() }
        assertNull(viewModel.uiState.value.account)
        assertEquals(SyncIndicator.Unknown, viewModel.uiState.value.syncIndicator)
    }

    private fun viewModel(): ProfileSheetViewModel {
        val shelves =
            ObserveHomeShelvesUseCase(
                sessions,
                FakeLibraryRepository(libraries = listOf(shelf), selectedLibrary = shelf),
                audiobooks,
                audiobooks,
                FakeConnectivityObserver(initiallyConnected = true),
                CatalogRefreshTracker(),
                settings,
                WallClock { 2_000L },
            )
        return ProfileSheetViewModel(
            observeSession = ObserveSessionUseCase(sessions),
            homeShelves = HomeShelvesSnapshot(shelves, background, unconfined),
            settingsSnapshot = AppSettingsSnapshot(settings, background),
            appSettingsStore = settings,
        )
    }
}
