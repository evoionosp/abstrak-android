package org.evoionosp.abstrak.domain.stats.usecase

import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.testing.FakeListeningStatsRepository
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.domain.testing.testListeningHistory
import org.evoionosp.abstrak.domain.testing.testRefreshListeningStatsUseCase
import org.junit.Assert.assertEquals
import org.junit.Test

class RefreshListeningStatsUseCaseTest {
    private val sessions = FakeSessionStore(LoginSession("access-1", "refresh-1", "user-1", "demo", "https://example.com"))
    private val repository = FakeListeningStatsRepository(testListeningHistory(readAtMillis = READ_AT))
    private var nowMillis = READ_AT
    private val refresh = testRefreshListeningStatsUseCase(sessions, repository) { nowMillis }

    @Test
    fun `a copy a few minutes old is left as it is, unless the read is forced`() =
        runTest {
            nowMillis = READ_AT + RefreshListeningStatsUseCase.FRESH_MILLIS - 1
            assertEquals(DomainResult.Success(Unit), refresh(force = false))
            assertEquals(emptyList<String>(), repository.refreshes)
            assertEquals(DomainResult.Success(Unit), refresh(force = true))
            assertEquals(listOf("access-1"), repository.refreshes)
        }

    @Test
    fun `an old copy is read again, as one from before the clock was set back, or none`() =
        runTest {
            nowMillis = READ_AT + RefreshListeningStatsUseCase.FRESH_MILLIS
            refresh(force = false)
            assertEquals(1, repository.refreshes.size)
            nowMillis = READ_AT - 1
            refresh(force = false)
            assertEquals(2, repository.refreshes.size)
            repository.history.value = null
            refresh(force = false)
            assertEquals(3, repository.refreshes.size)
        }

    @Test
    fun `with no one signed in, nothing is asked`() =
        runTest {
            sessions.clearSession()
            assertEquals(DomainResult.Failure(CatalogError.AUTH), refresh(force = true))
            assertEquals(emptyList<String>(), repository.refreshes)
        }

    @Test
    fun `a read that fails says why`() =
        runTest {
            repository.refreshResult = DomainResult.Failure(CatalogError.NETWORK)
            assertEquals(DomainResult.Failure(CatalogError.NETWORK), refresh(force = true))
        }

    private companion object {
        const val READ_AT = 1_700_000_000_000L
    }
}
