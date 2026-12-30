package org.evoionosp.abstrak.data.server.repository
import java.io.IOException
import java.net.UnknownHostException
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import org.evoionosp.abstrak.data.diagnostics.causeClasses
import org.evoionosp.abstrak.data.network.LocalNetworkAccessException
import org.evoionosp.abstrak.data.server.remote.api.ServerCheckServiceFactory
import org.evoionosp.abstrak.data.server.remote.mapper.toDomain
import org.evoionosp.abstrak.domain.connectivity.ConnectivityObserver
import org.evoionosp.abstrak.domain.server.model.ServerCheckResult
import org.evoionosp.abstrak.domain.server.model.ServerError
import org.evoionosp.abstrak.domain.server.model.ServerStatus
import org.evoionosp.abstrak.domain.server.repository.ServerRepository
import retrofit2.HttpException
import timber.log.Timber

@Singleton
class ServerRepositoryImpl
    @Inject
    constructor(
        private val serviceFactory: ServerCheckServiceFactory,
        private val connectivityObserver: ConnectivityObserver,
        @param:Named("io") private val ioDispatcher: CoroutineDispatcher,
    ) : ServerRepository {
        override suspend fun ping(baseUrl: String): ServerCheckResult<Boolean> =
            safeCall("ping") {
                val service = serviceFactory.create(baseUrl)
                service.ping().success
            }

        override suspend fun getStatus(baseUrl: String): ServerCheckResult<ServerStatus> =
            safeCall("status") {
                val service = serviceFactory.create(baseUrl)
                service.status().toDomain()
            }

        override suspend fun healthCheck(baseUrl: String): ServerCheckResult<Boolean> =
            withContext(ioDispatcher) {
                try {
                    val service = serviceFactory.create(baseUrl)
                    val response = service.healthCheck()
                    if (!response.isSuccessful) {
                        Timber.w("The server check's healthcheck failed with HTTP %d", response.code())
                        return@withContext ServerCheckResult.Failure(
                            error = ServerError.HEALTHCHECK_FAILED,
                            code = response.code(),
                        )
                    }
                    val body = response.body()?.trim().orEmpty()
                    if (body.equals("OK", ignoreCase = true)) {
                        ServerCheckResult.Success(true)
                    } else {
                        Timber.w("The server check's healthcheck answered something other than OK")
                        ServerCheckResult.Failure(ServerError.HEALTHCHECK_UNEXPECTED)
                    }
                } catch (exception: Exception) {
                    failure(exception, "healthcheck")
                }
            }

        private fun unknownHostError(): ServerCheckResult.Failure =
            if (connectivityObserver.isConnected()) {
                ServerCheckResult.Failure(ServerError.SERVER_NOT_FOUND)
            } else {
                ServerCheckResult.Failure(ServerError.NETWORK)
            }

        private suspend fun <T> safeCall(
            step: String,
            block: suspend () -> T,
        ): ServerCheckResult<T> =
            withContext(ioDispatcher) {
                try {
                    ServerCheckResult.Success(block())
                } catch (exception: Exception) {
                    failure(exception, step)
                }
            }

        /** The user starts a check and sees its result: online, a failure is a warning, since it says what stood in the way. */
        private fun failure(
            exception: Exception,
            step: String,
        ): ServerCheckResult.Failure {
            if (exception is CancellationException) throw exception
            return when (exception) {
                is HttpException -> {
                    Timber.w("The server check's %s failed with HTTP %d", step, exception.code())
                    ServerCheckResult.Failure(error = ServerError.HTTP, code = exception.code())
                }

                is IllegalArgumentException -> {
                    Timber.w(
                        "The server check's %s failed: the server address is invalid (%s)",
                        step,
                        exception.causeClasses(),
                    )
                    ServerCheckResult.Failure(ServerError.INVALID_BASE_URL)
                }

                is LocalNetworkAccessException -> {
                    Timber.d("The server check's %s needs local network access", step)
                    ServerCheckResult.Failure(ServerError.LOCAL_NETWORK_ACCESS)
                }

                is IOException -> {
                    val online = connectivityObserver.isConnected()
                    if (online) {
                        Timber.w("The server check's %s failed (%s)", step, exception.causeClasses())
                    } else {
                        Timber.d("The server check's %s failed: no connection (%s)", step, exception.causeClasses())
                    }
                    when {
                        exception is UnknownHostException -> unknownHostError()
                        online -> ServerCheckResult.Failure(ServerError.SERVER_UNREACHABLE)
                        else -> ServerCheckResult.Failure(ServerError.NETWORK)
                    }
                }

                else -> {
                    Timber.e(exception, "The server check's %s failed", step)
                    ServerCheckResult.Failure(ServerError.UNKNOWN)
                }
            }
        }
    }
