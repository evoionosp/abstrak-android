package org.evoionosp.abstrak.presentation.ui.catalog
import app.cash.turbine.test
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.evoionosp.abstrak.domain.download.model.BookDownloadSummary
import org.evoionosp.abstrak.domain.download.model.DownloadStatus
import org.evoionosp.abstrak.domain.download.model.DownloadedBook
import org.evoionosp.abstrak.domain.download.repository.DownloadRepository
import org.evoionosp.abstrak.domain.download.usecase.ObserveDownloadedBooksUseCase
import org.evoionosp.abstrak.domain.testing.FakeAppSettingsStore
import org.evoionosp.abstrak.domain.testing.FakeConnectivityObserver
import org.evoionosp.abstrak.domain.testing.FakeDownloadRepository
import org.evoionosp.abstrak.domain.testing.testAudiobook
import org.evoionosp.abstrak.presentation.ui.download.DownloadedBooksSnapshot
import org.evoionosp.abstrak.presentation.ui.model.toUiModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CatalogAvailabilityViewModelTest {
    private val connectivity = FakeConnectivityObserver(initiallyConnected = true)
    private val settings = FakeAppSettingsStore()
    private val downloads = FakeDownloadRepository()
    private val book = testAudiobook(id = "dune").toUiModel()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `availability is unknown until the network, offline mode and the downloads are read`() =
        runTest {
            val downloadsRead = MutableStateFlow(false)
            val slowDownloads =
                object : DownloadRepository by downloads {
                    override fun observeDownloadedBooks(): Flow<List<DownloadedBook>> =
                        downloads.observeDownloadedBooks().filter { downloadsRead.value }
                }
            val viewModel = viewModel(slowDownloads)
            viewModel.availability.test {
                val unknown = awaitItem()
                assertEquals(CatalogAvailability.Unknown, unknown)
                assertTrue(unknown.isPlayable(book))
                downloadsRead.value = true
                downloads.downloadedBooksFlow.value = listOf(downloaded("other", completedTracks = 1))
                assertEquals(CatalogAvailability(isOnline = true, downloadedBookIds = setOf("other")), awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `availability follows the network, offline mode and the downloaded books`() =
        runTest {
            val viewModel = viewModel()
            viewModel.availability.test {
                assertEquals(CatalogAvailability.Unknown, awaitItem())
                assertEquals(CatalogAvailability(isOnline = true), awaitItem())
                downloads.downloadedBooksFlow.value =
                    listOf(downloaded("partly", completedTracks = 1), downloaded("queued", completedTracks = 0))
                assertEquals(CatalogAvailability(isOnline = true, downloadedBookIds = setOf("partly")), awaitItem())
                connectivity.setConnected(false)
                assertEquals(CatalogAvailability(isOnline = false, downloadedBookIds = setOf("partly")), awaitItem())
                settings.setOfflineMode(true)
                assertEquals(
                    CatalogAvailability(isOnline = false, isOfflineMode = true, downloadedBookIds = setOf("partly")),
                    awaitItem(),
                )
                cancelAndIgnoreRemainingEvents()
            }
        }

    private fun TestScope.viewModel(downloadRepository: DownloadRepository = downloads) =
        CatalogAvailabilityViewModel(
            CatalogAvailabilitySource(
                connectivity,
                settings,
                DownloadedBooksSnapshot(ObserveDownloadedBooksUseCase(downloadRepository), backgroundScope),
                backgroundScope,
            ),
        )

    private fun downloaded(
        id: String,
        completedTracks: Int,
    ) = DownloadedBook(
        audiobook = testAudiobook(id = id),
        summary =
            BookDownloadSummary(
                audiobookId = id,
                totalTracks = 3,
                completedTracks = completedTracks,
                activeTracks = 3 - completedTracks,
                failedTracks = 0,
                bytesDownloaded = 0L,
                totalBytes = null,
                status = if (completedTracks == 3) DownloadStatus.COMPLETED else DownloadStatus.DOWNLOADING,
            ),
    )
}
