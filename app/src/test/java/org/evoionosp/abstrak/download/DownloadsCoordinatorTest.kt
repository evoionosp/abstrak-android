package org.evoionosp.abstrak.download

import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.data.connectivity.OfflineModeState
import org.evoionosp.abstrak.data.download.work.DownloadRecovery
import org.evoionosp.abstrak.domain.download.repository.DownloadRepository
import org.evoionosp.abstrak.domain.testing.FakeAppSettingsStore
import org.evoionosp.abstrak.domain.testing.FakeDownloadRepository
import org.evoionosp.abstrak.domain.testing.FakeLocalNetworkAccess
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadsCoordinatorTest {
    private val access = FakeLocalNetworkAccess()
    private var follows = 0
    private val recovery = mockk<DownloadRecovery> { coEvery { follow(access, any()) } answers { follows++ } }

    @Test
    fun `the storage is checked before what's queued goes back to work`() =
        runTest(UnconfinedTestDispatcher()) {
            val checked = CompletableDeferred<Unit>()
            backgroundScope.start(
                object : DownloadRepository by FakeDownloadRepository() {
                    override suspend fun reconcileStorage() = checked.await()
                },
            )
            assertEquals(0, follows)
            checked.complete(Unit)
            assertEquals(1, follows)
        }

    @Test
    fun `a storage check that fails doesn't keep what's queued from going back to work`() =
        runTest(UnconfinedTestDispatcher()) {
            backgroundScope.start(
                object : DownloadRepository by FakeDownloadRepository() {
                    override suspend fun reconcileStorage() = throw IllegalStateException("database or disk is full")
                },
            )
            assertEquals(1, follows)
        }

    private fun CoroutineScope.start(downloads: DownloadRepository) {
        val offlineMode = OfflineModeState(FakeAppSettingsStore(), this, UnconfinedTestDispatcher())
        DownloadsCoordinator(downloads, recovery, access, offlineMode, this).start()
    }
}
