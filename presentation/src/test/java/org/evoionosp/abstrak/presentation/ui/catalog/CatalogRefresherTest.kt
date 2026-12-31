package org.evoionosp.abstrak.presentation.ui.catalog

import android.util.Log
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.catalog.usecase.RefreshHomeCatalogResult
import org.evoionosp.abstrak.domain.catalog.usecase.RefreshHomeCatalogUseCase
import org.evoionosp.abstrak.domain.library.model.AudiobookLibrary
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.library.usecase.SelectLibraryUseCase
import org.evoionosp.abstrak.domain.stats.usecase.RefreshListeningStatsUseCase
import org.evoionosp.abstrak.domain.testing.FakeAppSettingsStore
import org.evoionosp.abstrak.domain.testing.FakeLibraryRepository
import org.evoionosp.abstrak.domain.testing.FakeLocalNetworkAccess
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.snackbar.SnackbarType
import org.evoionosp.abstrak.presentation.testing.CapturingTree
import org.evoionosp.abstrak.presentation.ui.localnetwork.LocalNetworkPrompt
import org.evoionosp.abstrak.presentation.ui.message.ShownErrors
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarMessage
import org.evoionosp.abstrak.presentation.ui.message.UiText
import org.evoionosp.abstrak.presentation.ui.settings.AppSettingsSnapshot
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import timber.log.Timber

@OptIn(ExperimentalCoroutinesApi::class)
class CatalogRefresherTest {
    private val refreshCatalog = mockk<RefreshHomeCatalogUseCase>()
    private val refreshStats = mockk<RefreshListeningStatsUseCase>(relaxed = true)
    private val libraries = FakeLibraryRepository(libraries = listOf(AudiobookLibrary("lib-2", "Attic", isSelected = false)))
    private val settings = FakeAppSettingsStore()
    private val snackbar = SnackbarController()
    private val messages = mutableListOf<SnackbarMessage>()
    private val logged = CapturingTree()
    private var leaves = 0

    @Before
    fun setUp() {
        ShownErrors.forgetAll()
        Timber.plant(logged)
    }

    @After
    fun tearDown() {
        Timber.uproot(logged)
    }

    @Test
    fun `an expired session leaves for the sign-in and says so, on a pull, a return to the app and a switch`() =
        runTest(UnconfinedTestDispatcher()) {
            coEvery { refreshCatalog(any(), any()) } returns RefreshHomeCatalogResult.SessionExpired
            val refresher = refresher()
            val expired = SnackbarMessage(UiText.Resource(R.string.error_session_expired), SnackbarType.WARNING)
            refresher.refresh()
            assertEquals(1 to listOf(expired), leaves to messages)
            refresher.refreshIfDue()
            assertEquals(2 to listOf(expired, expired), leaves to messages)
            refresher.switchTo("lib-2")
            assertEquals(3 to listOf(expired, expired, expired), leaves to messages)
            assertEquals(
                listOf("Showed warning SESSION_EXPIRED on Library refresh", "Showed warning SESSION_EXPIRED on Library switch"),
                breadcrumbs(),
            )
        }

    @Test
    fun `a switch that fails says so and refreshes nothing`() =
        runTest(UnconfinedTestDispatcher()) {
            libraries.selectResultOverride = DomainResult.Failure(CatalogError.UNKNOWN)
            refresher().switchTo("lib-2")
            assertEquals(listOf(SnackbarMessage(UiText.Resource(R.string.error_home_library_select), SnackbarType.ERROR)), messages)
            assertEquals(listOf("Showed error UNKNOWN on Library switch"), breadcrumbs())
            coVerify(exactly = 0) { refreshCatalog(any(), any()) }
            assertEquals(0, leaves)
        }

    @Test
    fun `a pull that fails says why, as a warning where the server had no part in it`() =
        runTest(UnconfinedTestDispatcher()) {
            val expected =
                mapOf(
                    CatalogError.CONNECTIVITY_UNAVAILABLE to (R.string.catalog_offline to SnackbarType.WARNING),
                    CatalogError.NO_AUDIOBOOK_LIBRARIES to (R.string.home_no_libraries to SnackbarType.WARNING),
                    CatalogError.AUTH to (R.string.error_server_denied to SnackbarType.ERROR),
                    CatalogError.NETWORK to (R.string.error_server_unreachable to SnackbarType.ERROR),
                    CatalogError.UNKNOWN to (R.string.error_unknown to SnackbarType.ERROR),
                )
            val refresher = refresher()
            for ((error, shown) in expected) {
                messages.clear()
                logged.entries.clear()
                coEvery { refreshCatalog(any(), any()) } returns RefreshHomeCatalogResult.Failure(error)
                refresher.refresh()
                val (text, type) = shown
                assertEquals(error.name, listOf(SnackbarMessage(UiText.Resource(text), type)), messages)
                assertEquals(listOf("Showed ${type.name.lowercase()} ${error.name} on Library refresh"), breadcrumbs())
            }
        }

    @Test
    fun `a refresh as the app comes back that fails says nothing`() =
        runTest(UnconfinedTestDispatcher()) {
            coEvery { refreshCatalog(any(), any()) } returns RefreshHomeCatalogResult.Failure(CatalogError.NETWORK)
            refresher().refreshIfDue()
            assertEquals(emptyList<SnackbarMessage>(), messages)
            assertEquals(emptyList<String>(), breadcrumbs())
        }

    @Test
    fun `a pull shows until the library's refresh is over, however long the stats take`() =
        runTest(UnconfinedTestDispatcher()) {
            val catalog = CompletableDeferred<RefreshHomeCatalogResult>()
            val stats = CompletableDeferred<Unit>()
            coEvery { refreshCatalog(any(), any()) } coAnswers { catalog.await() }
            coEvery { refreshStats(any()) } coAnswers {
                stats.await()
                DomainResult.Success(Unit)
            }
            val refresher = refresher()
            backgroundScope.launch { refresher.refresh() }
            assertTrue(refresher.isRefreshing.value)
            catalog.complete(RefreshHomeCatalogResult.Success)
            assertFalse(refresher.isRefreshing.value)
        }

    private suspend fun TestScope.refresher(): CatalogRefresher {
        val refresher =
            CatalogRefresher(
                refreshCatalog = refreshCatalog,
                refreshListeningStats = refreshStats,
                selectLibrary = SelectLibraryUseCase(libraries, settings),
                settingsSnapshot = AppSettingsSnapshot(settings, backgroundScope),
                snackbar = snackbar,
                localNetworkPrompt = LocalNetworkPrompt(snackbar, FakeLocalNetworkAccess()),
            )
        backgroundScope.launch { snackbar.messages.collect { messages += it } }
        backgroundScope.launch { refresher.sessionExpired.collect { leaves++ } }
        return refresher
    }

    private fun breadcrumbs(): List<String> = logged.entries.filter { it.priority == Log.INFO }.map { it.message }
}
