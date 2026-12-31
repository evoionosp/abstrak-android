package org.evoionosp.abstrak.domain.audiobook.usecase
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.testing.FakeAudiobookRepository
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.domain.testing.testAudiobook
import org.evoionosp.abstrak.domain.testing.testDetail
import org.evoionosp.abstrak.domain.testing.testGetValidSessionUseCase
import org.junit.Assert.assertEquals
import org.junit.Test

class RefreshAudiobookDetailUseCaseTest {
    private val repository = FakeAudiobookRepository()
    private val sessions = FakeSessionStore(LoginSession("token", "refresh", "user-1", "demo", "https://example.com"))
    private val refresh = RefreshAudiobookDetailUseCase(repository, testGetValidSessionUseCase(sessions))

    @Test
    fun `details of the book as the catalog dates it aren't asked of the server again`() =
        runTest {
            onDevice(catalogUpdatedAt = 1_000L, detailUpdatedAt = 1_000L)
            assertEquals(DomainResult.Success(Unit), refresh("lib-1", "book-1"))
            assertEquals(emptyList<Pair<String, String>>(), repository.refreshedDetails)
        }

    @Test
    fun `details older than the catalog's copy are asked of the server`() =
        runTest {
            onDevice(catalogUpdatedAt = 2_000L, detailUpdatedAt = 1_000L)
            refresh("lib-1", "book-1")
            assertEquals(listOf("lib-1" to "book-1"), repository.refreshedDetails)
        }

    @Test
    fun `details the device doesn't have are asked of the server`() =
        runTest {
            repository.setAudiobooks("lib-1", listOf(testAudiobook().copy(updatedAtMillis = 1_000L)))
            refresh("lib-1", "book-1")
            assertEquals(listOf("lib-1" to "book-1"), repository.refreshedDetails)
        }

    @Test
    fun `details are asked of the server while it's unknown when either copy was changed`() =
        runTest {
            onDevice(catalogUpdatedAt = null, detailUpdatedAt = 1_000L)
            refresh("lib-1", "book-1")
            onDevice(catalogUpdatedAt = 1_000L, detailUpdatedAt = null)
            refresh("lib-1", "book-1")
            onDevice(catalogUpdatedAt = null, detailUpdatedAt = null)
            refresh("lib-1", "book-1")
            assertEquals(3, repository.refreshedDetails.size)
        }

    @Test
    fun `details of a book the catalog doesn't have are asked of the server`() =
        runTest {
            repository.setDetail("lib-1", "book-1", testDetail().copy(updatedAtMillis = 1_000L))
            refresh("lib-1", "book-1")
            assertEquals(listOf("lib-1" to "book-1"), repository.refreshedDetails)
        }

    @Test
    fun `the server's answer is the refresh's result`() =
        runTest {
            repository.refreshDetailResult = DomainResult.Failure(CatalogError.NETWORK)
            onDevice(catalogUpdatedAt = 2_000L, detailUpdatedAt = 1_000L)
            assertEquals(repository.refreshDetailResult, refresh("lib-1", "book-1"))
        }

    @Test
    fun `with no one signed in, nothing is asked of the server`() =
        runTest {
            sessions.clearSession()
            assertEquals(DomainResult.Failure(CatalogError.AUTH), refresh("lib-1", "book-1"))
            assertEquals(emptyList<Pair<String, String>>(), repository.refreshedDetails)
        }

    private fun onDevice(
        catalogUpdatedAt: Long?,
        detailUpdatedAt: Long?,
    ) {
        repository.setAudiobooks("lib-1", listOf(testAudiobook().copy(updatedAtMillis = catalogUpdatedAt)))
        repository.setDetail("lib-1", "book-1", testDetail().copy(updatedAtMillis = detailUpdatedAt))
    }
}
