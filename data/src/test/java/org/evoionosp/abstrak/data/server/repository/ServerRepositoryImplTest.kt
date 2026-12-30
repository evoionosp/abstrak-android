package org.evoionosp.abstrak.data.server.repository
import io.mockk.every
import io.mockk.mockk
import java.net.UnknownHostException
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.evoionosp.abstrak.data.server.remote.api.ServerCheckServiceFactory
import org.evoionosp.abstrak.data.test.DEAD_URL
import org.evoionosp.abstrak.data.test.FakeConnectivityObserver
import org.evoionosp.abstrak.data.test.MockWebServerRule
import org.evoionosp.abstrak.data.test.testManagedClients
import org.evoionosp.abstrak.domain.server.model.ServerCheckResult
import org.evoionosp.abstrak.domain.server.model.ServerError
import org.evoionosp.abstrak.domain.server.model.ServerStatus
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

class ServerRepositoryImplTest {
    @get:Rule
    val serverRule = MockWebServerRule()
    private val testDispatcher = StandardTestDispatcher()
    private val repository =
        ServerRepositoryImpl(
            serviceFactory = ServerCheckServiceFactory(testManagedClients()),
            connectivityObserver = FakeConnectivityObserver(),
            ioDispatcher = testDispatcher,
        )

    @Test
    fun `ping maps success flag and http failures`() =
        runTest(testDispatcher) {
            serverRule.enqueueJson(200, """{"success": true}""")
            assertEquals(
                ServerCheckResult.Success(true),
                repository.ping(serverRule.baseUrl()),
            )
            serverRule.enqueueJson(500, "{}")
            assertEquals(
                ServerCheckResult.Failure(ServerError.HTTP, 500),
                repository.ping(serverRule.baseUrl()),
            )
        }

    @Test
    fun `getStatus maps the server status`() =
        runTest(testDispatcher) {
            serverRule.enqueueJson(
                200,
                """{"app": "audiobookshelf", "serverVersion": "2.0.0", "isInit": true,
                    "language": "en", "authMethods": ["local"],
                    "authFormData": {"authLoginCustomMessage": "Hi"}}""",
            )
            assertEquals(
                ServerCheckResult.Success(
                    ServerStatus(
                        app = "audiobookshelf",
                        serverVersion = "2.0.0",
                        isInit = true,
                        language = "en",
                        authMethods = listOf("local"),
                        authLoginCustomMessage = "Hi",
                    ),
                ),
                repository.getStatus(serverRule.baseUrl()),
            )
        }

    @Test
    fun `healthCheck accepts ok case-insensitively`() =
        runTest(testDispatcher) {
            serverRule.enqueuePlainText(200, "OK")
            assertEquals(
                ServerCheckResult.Success(true),
                repository.healthCheck(serverRule.baseUrl()),
            )
            serverRule.enqueuePlainText(200, "ok")
            assertEquals(
                ServerCheckResult.Success(true),
                repository.healthCheck(serverRule.baseUrl()),
            )
        }

    @Test
    fun `healthCheck rejects unexpected bodies and failed responses`() =
        runTest(testDispatcher) {
            serverRule.enqueuePlainText(200, "DOWN")
            assertEquals(
                ServerCheckResult.Failure(ServerError.HEALTHCHECK_UNEXPECTED),
                repository.healthCheck(serverRule.baseUrl()),
            )
            serverRule.enqueuePlainText(500, "DOWN")
            assertEquals(
                ServerCheckResult.Failure(ServerError.HEALTHCHECK_FAILED, 500),
                repository.healthCheck(serverRule.baseUrl()),
            )
        }

    @Test
    fun `healthCheck maps transport and invalid url failures`() =
        runTest(testDispatcher) {
            assertEquals(
                ServerCheckResult.Failure(ServerError.INVALID_BASE_URL),
                repository.healthCheck(""),
            )
            val deadUrl = DEAD_URL
            serverRule.server.shutdown()
            assertEquals(
                ServerCheckResult.Failure(ServerError.SERVER_UNREACHABLE),
                repository.healthCheck(deadUrl),
            )
        }

    @Test
    fun `healthCheck maps http failures from the service`() =
        runTest(testDispatcher) {
            val failingFactory = mockk<ServerCheckServiceFactory>()
            every { failingFactory.create(any()) } throws
                HttpException(Response.error<String>(500, "".toResponseBody("text/plain".toMediaType())))
            val failingRepository =
                ServerRepositoryImpl(
                    serviceFactory = failingFactory,
                    connectivityObserver = FakeConnectivityObserver(),
                    ioDispatcher = testDispatcher,
                )
            assertEquals(
                ServerCheckResult.Failure(ServerError.HTTP, 500),
                failingRepository.healthCheck(serverRule.baseUrl()),
            )
        }

    @Test
    fun `unresolvable host while online maps to server not found`() =
        runTest(testDispatcher) {
            // the lookup fails the same way whatever this machine's own DNS or proxy does
            val unknownHost = mockk<ServerCheckServiceFactory>()
            every { unknownHost.create(any()) } throws UnknownHostException("invalid.invalid")
            val offline =
                ServerRepositoryImpl(
                    serviceFactory = unknownHost,
                    connectivityObserver = FakeConnectivityObserver(),
                    ioDispatcher = testDispatcher,
                )
            assertEquals(
                ServerCheckResult.Failure(ServerError.SERVER_NOT_FOUND),
                offline.ping("http://invalid.invalid/"),
            )
            assertEquals(
                ServerCheckResult.Failure(ServerError.SERVER_NOT_FOUND),
                offline.healthCheck("http://invalid.invalid/"),
            )
        }

    @Test
    fun `a server that refuses the connection is out of reach while online, and no connection while offline`() =
        runTest(testDispatcher) {
            val deadUrl = DEAD_URL
            serverRule.server.shutdown()
            assertEquals(ServerCheckResult.Failure(ServerError.SERVER_UNREACHABLE), repository.ping(deadUrl))
            val offlineRepository =
                ServerRepositoryImpl(
                    serviceFactory = ServerCheckServiceFactory(testManagedClients()),
                    connectivityObserver = FakeConnectivityObserver(connected = false),
                    ioDispatcher = testDispatcher,
                )
            assertEquals(ServerCheckResult.Failure(ServerError.NETWORK), offlineRepository.ping(deadUrl))
        }

    @Test
    fun `unresolvable host while offline maps to network`() =
        runTest(testDispatcher) {
            val offlineRepository =
                ServerRepositoryImpl(
                    serviceFactory = ServerCheckServiceFactory(testManagedClients()),
                    connectivityObserver = FakeConnectivityObserver(connected = false),
                    ioDispatcher = testDispatcher,
                )
            assertEquals(
                ServerCheckResult.Failure(ServerError.NETWORK),
                offlineRepository.ping("http://invalid.invalid/"),
            )
        }

    @Test
    fun `repositories map network and invalid url failures`() =
        runTest(testDispatcher) {
            val deadUrl = DEAD_URL
            serverRule.server.shutdown()
            assertEquals(
                ServerCheckResult.Failure(ServerError.SERVER_UNREACHABLE),
                repository.ping(deadUrl),
            )
            assertEquals(
                ServerCheckResult.Failure(ServerError.INVALID_BASE_URL),
                repository.getStatus(""),
            )
        }
}
