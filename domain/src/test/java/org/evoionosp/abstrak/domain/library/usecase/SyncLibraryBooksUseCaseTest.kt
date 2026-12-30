package org.evoionosp.abstrak.domain.library.usecase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.library.model.SyncStatus
import org.evoionosp.abstrak.domain.library.sync.LibrarySyncPolicy
import org.evoionosp.abstrak.domain.server.AskedByUser
import org.evoionosp.abstrak.domain.testing.FakeAudiobookRepository
import org.evoionosp.abstrak.domain.testing.FakeServerReachability
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncLibraryBooksUseCaseTest {
    private val audiobooks = FakeAudiobookRepository()
    private val reachability = FakeServerReachability()
    private val useCase = SyncLibraryBooksUseCase(audiobooks, reachability) { NOW }

    @Test
    fun `syncs a library that never synced`() =
        runTest {
            assertEquals(DomainResult.Success(Unit), sync(force = false))
            assertEquals(listOf("lib-1"), audiobooks.refreshedBookLibraries)
        }

    @Test
    fun `skips a library that synced within the day`() =
        runTest {
            audiobooks.syncStatus = SyncStatus.Success(lastSyncedAtMillis = NOW - LibrarySyncPolicy.INTERVAL_MILLIS + 1)
            assertNull(sync(force = false))
            assertFalse(useCase.isDue("lib-1"))
            assertEquals(emptyList<String>(), audiobooks.refreshedBookLibraries)
        }

    @Test
    fun `due follows the last sync even while one shows as running or failed`() =
        runTest {
            audiobooks.syncStatus = SyncStatus.Syncing(lastSyncedAtMillis = NOW - LibrarySyncPolicy.INTERVAL_MILLIS)
            assertTrue(useCase.isDue("lib-1"))
            audiobooks.syncStatus = SyncStatus.Failed(CatalogError.NETWORK, lastSyncedAtMillis = NOW)
            assertFalse(useCase.isDue("lib-1"))
        }

    @Test
    fun `a forced sync runs however recent the last one`() =
        runTest {
            audiobooks.syncStatus = SyncStatus.Success(lastSyncedAtMillis = NOW)
            assertEquals(DomainResult.Success(Unit), sync(force = true))
            assertEquals(listOf("lib-1"), audiobooks.refreshedBookLibraries)
        }

    @Test
    fun `passes the repository's failure on`() =
        runTest {
            audiobooks.refreshBooksResult = DomainResult.Failure(CatalogError.NETWORK)
            assertEquals(DomainResult.Failure(CatalogError.NETWORK), sync(force = false))
        }

    @Test
    fun `a trigger arriving during a sync joins it, one request and its answer for both`() =
        runTest {
            val release = holdSyncs()
            val first = async { sync(force = false) }
            runCurrent()
            val second = async { sync(force = false) }
            runCurrent()
            release.complete(Unit)
            assertEquals(DomainResult.Success(Unit), first.await())
            assertEquals(DomainResult.Success(Unit), second.await())
            assertEquals(listOf("lib-1"), audiobooks.refreshedBookLibraries)
        }

    @Test
    fun `a pull to refresh during an automatic sync joins it instead of syncing again after it`() =
        runTest {
            audiobooks.syncStatus = SyncStatus.Success(lastSyncedAtMillis = NOW - LibrarySyncPolicy.INTERVAL_MILLIS)
            val release = holdSyncs()
            val automatic = async { sync(force = false) }
            runCurrent()
            val pull = async { sync(force = true) }
            runCurrent()
            release.complete(Unit)
            assertEquals(DomainResult.Success(Unit), automatic.await())
            assertEquals(DomainResult.Success(Unit), pull.await())
            assertEquals(listOf("lib-1"), audiobooks.refreshedBookLibraries)
        }

    @Test
    fun `a library's first sync is the one sync of it, a pull to refresh during it included`() =
        runTest {
            val release = holdSyncs()
            val first = async { sync(force = false) }
            runCurrent()
            val pull = async { sync(force = true) }
            val trigger = async { sync(force = false) }
            runCurrent()
            release.complete(Unit)
            listOf(first, pull, trigger).forEach { assertEquals(DomainResult.Success(Unit), it.await()) }
            assertEquals(listOf("lib-1"), audiobooks.refreshedBookLibraries)
        }

    @Test
    fun `a pull to refresh that joins a check finding the library not due still syncs it, once`() =
        runTest {
            audiobooks.syncStatus = SyncStatus.Success(lastSyncedAtMillis = NOW)
            val otherLibrary = CompletableDeferred<Unit>()
            audiobooks.onRefreshBooks = { libraryId -> if (libraryId == "lib-2") otherLibrary.await() }
            // another library's sync holds the turn, so the automatic check waits for it, with the pull joining it
            val other = async { useCase("https://example.com", "token", "lib-2", force = true) }
            runCurrent()
            val automatic = async { sync(force = false) }
            runCurrent()
            val pull = async { sync(force = true) }
            runCurrent()
            otherLibrary.complete(Unit)
            other.await()
            assertNull(automatic.await())
            assertEquals(DomainResult.Success(Unit), pull.await())
            assertEquals(listOf("lib-2", "lib-1"), audiobooks.refreshedBookLibraries)
        }

    @Test
    fun `libraries sync one at a time`() =
        runTest {
            val release = holdSyncs()
            val first = async { sync(force = true) }
            runCurrent()
            val other = async { useCase("https://example.com", "token", "lib-2", force = true) }
            runCurrent()
            assertEquals(listOf("lib-1"), audiobooks.refreshedBookLibraries)
            release.complete(Unit)
            first.await()
            other.await()
            assertEquals(listOf("lib-1", "lib-2"), audiobooks.refreshedBookLibraries)
        }

    @Test
    fun `while the server is out of reach a pull does not join the background sync of the same library`() =
        runTest { pullWhileSyncing("lib-1") }

    @Test
    fun `while the server is out of reach a pull does not wait for another library's turn`() = runTest { pullWhileSyncing("lib-2") }

    private suspend fun TestScope.pullWhileSyncing(backgroundLibrary: String) {
        val release = CompletableDeferred<Unit>()
        audiobooks.onRefreshBooks = { if (!AskedByUser.isCurrent()) release.await() }
        val background = async { useCase("https://example.com", "token", backgroundLibrary, force = false) }
        runCurrent()
        reachability.unreachable = true
        val pull = async { AskedByUser.run { sync(force = true) } }
        runCurrent()
        assertTrue(pull.isCompleted)
        assertEquals(DomainResult.Success(Unit), pull.await())
        assertEquals(listOf(backgroundLibrary, "lib-1"), audiobooks.refreshedBookLibraries)
        assertFalse(background.isCompleted)
        release.complete(Unit)
        background.await()
    }

    /** Holds each sync on its way until the returned signal, then has it finish as a successful sync does. */
    private fun holdSyncs(): CompletableDeferred<Unit> {
        val release = CompletableDeferred<Unit>()
        audiobooks.onRefreshBooks = { libraryId ->
            release.await()
            audiobooks.setSyncStatus(libraryId, SyncStatus.Success(lastSyncedAtMillis = NOW))
        }
        return release
    }

    private suspend fun sync(force: Boolean): DomainResult<Unit>? =
        useCase(baseUrl = "https://example.com", accessToken = "token", libraryId = "lib-1", force = force)

    private companion object {
        const val NOW = 1_700_000_000_000L
    }
}
