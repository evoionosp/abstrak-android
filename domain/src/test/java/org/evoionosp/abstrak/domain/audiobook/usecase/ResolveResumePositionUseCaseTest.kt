package org.evoionosp.abstrak.domain.audiobook.usecase
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.playback.ProgressMerge
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.testing.FakeAudiobookRepository
import org.evoionosp.abstrak.domain.testing.FakePendingProgressStore
import org.evoionosp.abstrak.domain.testing.FakeServerReachability
import org.evoionosp.abstrak.domain.testing.testAudiobook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResolveResumePositionUseCaseTest {
    private val repository = FakeAudiobookRepository()
    private val store = FakePendingProgressStore()
    private val reachability = FakeServerReachability()
    private val useCase = ResolveResumePositionUseCase(repository, store, reachability)

    @Test
    fun `Play waits a moment for the server's place, and not at all while the server is out of reach`() {
        assertEquals(ResolveResumePositionUseCase.SERVER_WAIT_MILLIS, useCase.serverWaitMillis())
        reachability.unreachable = true
        assertEquals(0L, useCase.serverWaitMillis())
    }

    @Test
    fun `on the device, a queued save newer than the book's record wins`() =
        runTest {
            store.put("lib-1", "book-1", at(600.0, lastUpdateMillis = 2L))
            repository.deviceProgress.value = mapOf("book-1" to at(120.0, lastUpdateMillis = 1L))
            assertEquals(at(600.0, lastUpdateMillis = 2L), useCase.onDevice(testAudiobook()))
        }

    @Test
    fun `on the device, the book's newer record wins over an older queued save`() =
        runTest {
            store.put("lib-1", "book-1", at(600.0, lastUpdateMillis = 1L))
            repository.deviceProgress.value = mapOf("book-1" to at(120.0, lastUpdateMillis = 2L))
            assertEquals(120.0, useCase.onDevice(testAudiobook()).currentTimeSeconds, 0.0)
        }

    @Test
    fun `on the device, each place alone is the device's`() =
        runTest {
            store.put("lib-1", "book-1", at(60.0, lastUpdateMillis = 1L))
            assertEquals(60.0, useCase.onDevice(testAudiobook()).currentTimeSeconds, 0.0)
            store.remove(store.get("book-1")!!)
            repository.deviceProgress.value = mapOf("book-1" to at(42.0, lastUpdateMillis = 1L))
            assertEquals(42.0, useCase.onDevice(testAudiobook()).currentTimeSeconds, 0.0)
        }

    @Test
    fun `with neither, the catalog's place is the device's, undated, and with none it starts at 0 00`() =
        runTest {
            val fromCatalog = useCase.onDevice(testAudiobook().copy(progressSeconds = 5.0))
            assertEquals(5.0, fromCatalog.currentTimeSeconds, 0.0)
            assertEquals(0L, fromCatalog.lastUpdateMillis)
            assertEquals(0.0, ResolveResumePositionUseCase.startSeconds(useCase.onDevice(testAudiobook())), 0.0)
        }

    @Test
    fun `the device's place never asks the server`() =
        runTest {
            useCase.onDevice(testAudiobook())
            assertTrue(repository.fetchedProgressBooks.isEmpty())
        }

    @Test
    fun `the server's record, none when it has none or can't be asked`() =
        runTest {
            repository.fetchProgressResult = DomainResult.Success(at(120.0, lastUpdateMillis = 3L))
            assertEquals(at(120.0, lastUpdateMillis = 3L), useCase.fromServer("https://example.com", "token", "book-1"))
            repository.fetchProgressResult = DomainResult.Success(null)
            assertNull(useCase.fromServer("https://example.com", "token", "book-1"))
            repository.fetchProgressResult = DomainResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE)
            assertNull(useCase.fromServer("https://example.com", "token", "book-1"))
            assertEquals(listOf("book-1", "book-1", "book-1"), repository.fetchedProgressBooks)
        }

    @Test
    fun `a server record newer than the device's wins, and a tie goes to the server's`() =
        runTest {
            store.put("lib-1", "book-1", at(600.0, lastUpdateMillis = 1L))
            val device = useCase.onDevice(testAudiobook())
            assertEquals(200.0, ProgressMerge.newest(device, at(200.0, lastUpdateMillis = 2L))!!.currentTimeSeconds, 0.0)
            assertEquals(120.0, ProgressMerge.newest(device, at(120.0, lastUpdateMillis = 1L))!!.currentTimeSeconds, 0.0)
            assertEquals(600.0, ProgressMerge.newest(device, at(120.0, lastUpdateMillis = 0L))!!.currentTimeSeconds, 0.0)
        }

    @Test
    fun `a finished book starts over`() {
        val finished = PlaybackProgress(298.0, durationSeconds = 300.0, isFinished = true)
        assertEquals(0.0, ResolveResumePositionUseCase.startSeconds(finished), 0.0)
        assertEquals(120.0, ResolveResumePositionUseCase.startSeconds(at(120.0)), 0.0)
    }

    private fun at(
        seconds: Double,
        lastUpdateMillis: Long = 0L,
    ) = PlaybackProgress(seconds, durationSeconds = 300.0, isFinished = false, lastUpdateMillis = lastUpdateMillis)
}
