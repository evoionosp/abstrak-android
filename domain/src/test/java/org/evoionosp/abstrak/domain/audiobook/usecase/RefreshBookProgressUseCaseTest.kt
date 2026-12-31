package org.evoionosp.abstrak.domain.audiobook.usecase

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.testing.FakeAudiobookRepository
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.domain.testing.testGetValidSessionUseCase
import org.junit.Assert.assertEquals
import org.junit.Test

class RefreshBookProgressUseCaseTest {
    private val place = PlaybackProgress(120.0, 300.0, isFinished = false, lastUpdateMillis = 5L)
    private val repository = FakeAudiobookRepository(fetchProgressResult = DomainResult.Success(place))
    private val sessions = FakeSessionStore(LoginSession("token", "refresh", "user-1", "demo", "https://example.com"))
    private val refresh = RefreshBookProgressUseCase(repository, testGetValidSessionUseCase(sessions))

    @Test
    fun `the server's place of the book comes to the device's record`() =
        runTest {
            refresh("book-1")
            assertEquals(place, ObserveBookProgressUseCase(repository)("book-1").first())
        }

    @Test
    fun `with no one signed in, nothing is asked of the server`() =
        runTest {
            sessions.clearSession()
            refresh("book-1")
            assertEquals(emptyList<String>(), repository.fetchedProgressBooks)
        }
}
