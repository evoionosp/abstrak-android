package org.evoionosp.abstrak.data.auth.repository
import java.io.IOException
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import org.evoionosp.abstrak.data.auth.remote.api.LoginServiceFactory
import org.evoionosp.abstrak.data.auth.remote.dto.LoginRequestDto
import org.evoionosp.abstrak.data.auth.remote.mapper.toDomain
import org.evoionosp.abstrak.data.diagnostics.causeClasses
import org.evoionosp.abstrak.data.network.LocalNetworkAccessException
import org.evoionosp.abstrak.data.network.meansUnreachable
import org.evoionosp.abstrak.domain.auth.model.AuthError
import org.evoionosp.abstrak.domain.auth.model.LoginResult
import org.evoionosp.abstrak.domain.auth.repository.AuthRepository
import org.evoionosp.abstrak.domain.connectivity.ConnectivityObserver
import retrofit2.HttpException
import timber.log.Timber

@Singleton
class AuthRepositoryImpl
    @Inject
    constructor(
        private val serviceFactory: LoginServiceFactory,
        private val connectivityObserver: ConnectivityObserver,
        @param:Named("io") private val ioDispatcher: CoroutineDispatcher,
    ) : AuthRepository {
        override suspend fun login(
            baseUrl: String,
            username: String,
            password: String,
        ): LoginResult =
            withContext(ioDispatcher) {
                try {
                    val service = serviceFactory.create(baseUrl)
                    val response =
                        service.login(
                            request =
                                LoginRequestDto(
                                    username = username,
                                    password = password,
                                ),
                        )
                    LoginResult.Success(response.toDomain())
                } catch (exception: HttpException) {
                    if (exception.code() == 401) {
                        Timber.d("Signing in failed with HTTP 401")
                    } else {
                        Timber.w("Signing in failed with HTTP %d", exception.code())
                    }
                    LoginResult.Failure(
                        error = AuthError.HTTP,
                        code = exception.code(),
                    )
                } catch (exception: IllegalArgumentException) {
                    Timber.w("Signing in failed: the server address is invalid (%s)", exception.causeClasses())
                    LoginResult.Failure(error = AuthError.INVALID_BASE_URL)
                } catch (exception: IOException) {
                    // online, the server refused the sign-in's connection or didn't answer in time
                    if (connectivityObserver.isConnected() && exception !is LocalNetworkAccessException) {
                        Timber.d("Signing in failed: the server didn't answer (%s)", exception.causeClasses())
                        LoginResult.Failure(error = AuthError.SERVER_UNREACHABLE)
                    } else {
                        Timber.d("Signing in failed: no connection (%s)", exception.causeClasses())
                        LoginResult.Failure(error = AuthError.NETWORK)
                    }
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    Timber.e(exception, "Signing in failed")
                    LoginResult.Failure(error = AuthError.UNEXPECTED)
                }
            }

        override suspend fun refreshSession(
            baseUrl: String,
            refreshToken: String,
        ): LoginResult =
            withContext(ioDispatcher) {
                try {
                    val response =
                        serviceFactory.create(baseUrl).refreshToken(
                            refreshToken = refreshToken,
                        )
                    LoginResult.Success(response.toDomain())
                } catch (exception: HttpException) {
                    // a refresh the server turns down can end the session: rare, and what a user would report
                    Timber.w("Refreshing the session failed with HTTP %d", exception.code())
                    LoginResult.Failure(
                        error = AuthError.HTTP,
                        code = exception.code(),
                    )
                } catch (exception: IllegalArgumentException) {
                    Timber.e(
                        "Refreshing the session failed: the server address is invalid (%s)",
                        exception.causeClasses(),
                    )
                    LoginResult.Failure(error = AuthError.INVALID_BASE_URL)
                } catch (exception: IOException) {
                    Timber.d("Refreshing the session failed: no connection (%s)", exception.causeClasses())
                    LoginResult.Failure(
                        error =
                            if (exception.meansUnreachable(isCanceled = false) && connectivityObserver.isConnected()) {
                                AuthError.SERVER_UNREACHABLE
                            } else {
                                AuthError.NETWORK
                            },
                    )
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    Timber.e(exception, "Refreshing the session failed")
                    LoginResult.Failure(error = AuthError.UNEXPECTED)
                }
            }
    }
