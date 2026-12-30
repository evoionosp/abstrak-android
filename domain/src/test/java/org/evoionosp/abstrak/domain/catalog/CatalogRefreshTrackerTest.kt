package org.evoionosp.abstrak.domain.catalog
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.catalog.usecase.RefreshHomeCatalogResult
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CatalogRefreshTrackerTest {
    @Test
    fun `a refresh counts as running until it returns, and what it found is kept for its sign-in`() =
        runTest {
            val tracker = CatalogRefreshTracker()
            val answer = CompletableDeferred<RefreshHomeCatalogResult>()
            val refresh = async { tracker.track("sign-in-1") { answer.await() } }
            runCurrent()
            assertTrue(tracker.refreshes.value.isRunning)
            val found = RefreshHomeCatalogResult.Failure(CatalogError.NO_AUDIOBOOK_LIBRARIES)
            answer.complete(found)
            assertEquals(found, refresh.await())
            assertFalse(tracker.refreshes.value.isRunning)
            assertEquals(found, tracker.refreshes.value.lastFor("sign-in-1"))
            assertNull(tracker.refreshes.value.lastFor("sign-in-2"))
        }

    @Test
    fun `refreshes running together are all counted, and the last to finish is kept`() =
        runTest {
            val tracker = CatalogRefreshTracker()
            val first = CompletableDeferred<RefreshHomeCatalogResult>()
            val second = CompletableDeferred<RefreshHomeCatalogResult>()
            val one = async { tracker.track("sign-in-1") { first.await() } }
            val two = async { tracker.track("sign-in-1") { second.await() } }
            runCurrent()
            assertEquals(2, tracker.refreshes.value.running)
            second.complete(RefreshHomeCatalogResult.Failure(CatalogError.NETWORK))
            two.await()
            assertTrue(tracker.refreshes.value.isRunning)
            first.complete(RefreshHomeCatalogResult.Success)
            one.await()
            assertFalse(tracker.refreshes.value.isRunning)
            assertEquals(RefreshHomeCatalogResult.Success, tracker.refreshes.value.lastFor("sign-in-1"))
        }

    @Test
    fun `a refresh that throws stops counting as running, and leaves what the last one found`() =
        runTest {
            val tracker = CatalogRefreshTracker()
            tracker.track("sign-in-1") { RefreshHomeCatalogResult.Failure(CatalogError.NETWORK) }
            val thrown = runCatching { tracker.track("sign-in-1") { error("database gone") } }
            assertTrue(thrown.isFailure)
            assertFalse(tracker.refreshes.value.isRunning)
            assertEquals(
                RefreshHomeCatalogResult.Failure(CatalogError.NETWORK),
                tracker.refreshes.value.lastFor("sign-in-1"),
            )
        }
}
