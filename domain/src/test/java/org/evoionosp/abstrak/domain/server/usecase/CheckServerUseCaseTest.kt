package org.evoionosp.abstrak.domain.server.usecase
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.server.model.ServerCheckResult
import org.evoionosp.abstrak.domain.server.model.ServerError
import org.evoionosp.abstrak.domain.server.model.ServerStatus
import org.evoionosp.abstrak.domain.testing.FakeServerRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckServerUseCaseTest {
    private val status =
        ServerStatus(
            app = "audiobookshelf",
            serverVersion = "2.0.0",
            language = "en-US",
            authLoginCustomMessage = "",
        )

    @Test
    fun `a server that answers, says what it is and is healthy passes, with what it is`() =
        runTest {
            val repository =
                FakeServerRepository(
                    pingResult = ServerCheckResult.Success(true),
                    statusResult = ServerCheckResult.Success(status),
                )
            val result = CheckServerUseCase(repository)("https://example.com")
            assertEquals(ServerCheckResult.Success(status), result)
        }

    @Test
    fun `passes a ping failure through without fetching status`() =
        runTest {
            val repository =
                FakeServerRepository(
                    pingResult = ServerCheckResult.Failure(ServerError.NETWORK),
                )
            val result = CheckServerUseCase(repository)("https://example.com")
            assertEquals(ServerCheckResult.Failure(ServerError.NETWORK), result)
            assertEquals(0, repository.statusCallCount)
        }

    @Test
    fun `maps a negative ping to PING_FAILED without fetching status`() =
        runTest {
            val repository =
                FakeServerRepository(
                    pingResult = ServerCheckResult.Success(false),
                )
            val result = CheckServerUseCase(repository)("https://example.com")
            assertEquals(ServerCheckResult.Failure(ServerError.PING_FAILED), result)
            assertEquals(0, repository.statusCallCount)
        }

    @Test
    fun `passes a status failure through after a successful ping`() =
        runTest {
            val repository =
                FakeServerRepository(
                    pingResult = ServerCheckResult.Success(true),
                    statusResult = ServerCheckResult.Failure(ServerError.HTTP, code = 500),
                )
            val result = CheckServerUseCase(repository)("https://example.com")
            assertTrue(result is ServerCheckResult.Failure)
            assertEquals(ServerError.HTTP, (result as ServerCheckResult.Failure).error)
        }

    @Test
    fun `passes a health check failure through, whatever the server says it is`() =
        runTest {
            val expected = ServerCheckResult.Failure(ServerError.HEALTHCHECK_UNEXPECTED)
            val repository = FakeServerRepository(statusResult = ServerCheckResult.Success(status), healthResult = expected)
            assertEquals(expected, CheckServerUseCase(repository)("https://example.com"))
        }

    @Test
    fun `an unhealthy server fails the check`() =
        runTest {
            val repository = FakeServerRepository(healthResult = ServerCheckResult.Success(false))
            assertEquals(ServerCheckResult.Failure(ServerError.HEALTHCHECK_FAILED), CheckServerUseCase(repository)("https://example.com"))
        }

    @Test
    fun `a server that doesn't say what it is isn't asked for its health`() =
        runTest {
            val repository = FakeServerRepository(statusResult = ServerCheckResult.Failure(ServerError.HTTP, code = 500))
            assertEquals(ServerCheckResult.Failure(ServerError.HTTP, code = 500), CheckServerUseCase(repository)("https://example.com"))
            assertEquals(0, repository.healthCallCount)
        }
}
