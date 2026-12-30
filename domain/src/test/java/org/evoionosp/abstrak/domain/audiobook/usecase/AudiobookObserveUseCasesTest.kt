package org.evoionosp.abstrak.domain.audiobook.usecase
import app.cash.turbine.test
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.testing.FakeAudiobookRepository
import org.evoionosp.abstrak.domain.testing.testAudiobook
import org.evoionosp.abstrak.domain.testing.testDetail
import org.junit.Assert.assertEquals
import org.junit.Test

class AudiobookObserveUseCasesTest {
    @Test
    fun `observe use cases emit the repository state`() =
        runTest {
            val repository = FakeAudiobookRepository()
            val place = PlaybackProgress(120.0, 300.0, isFinished = false, lastUpdateMillis = 5L)
            repository.deviceProgress.value = mapOf("book-3" to place)
            repository.setDetail("lib-1", "book-1", testDetail())
            ObserveBookProgressUseCase(repository)("book-3").test {
                assertEquals(place, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            ObserveAudiobookDetailUseCase(repository)("lib-1", "book-1").test {
                assertEquals(testDetail(), awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            repository.setAudiobooks("lib-1", listOf(testAudiobook(), testAudiobook(id = "book-2")))
            ObserveAudiobookUseCase(repository)("lib-1", "book-2").test {
                assertEquals(testAudiobook(id = "book-2"), awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `refresh use cases delegate results to the repository`() =
        runTest {
            val repository =
                FakeAudiobookRepository(
                    refreshDetailResult = DomainResult.Failure(CatalogError.NOT_FOUND),
                    refreshProgressResult = DomainResult.Failure(CatalogError.NETWORK),
                )
            assertEquals(
                DomainResult.Failure(CatalogError.NOT_FOUND),
                RefreshAudiobookDetailUseCase(repository)("https://example.com", "token", "lib-1", "book-1"),
            )
            assertEquals(
                DomainResult.Failure(CatalogError.NETWORK),
                RefreshProgressUseCase(repository)("https://example.com", "token"),
            )
            assertEquals(1, repository.progressRefreshes)
        }
}
