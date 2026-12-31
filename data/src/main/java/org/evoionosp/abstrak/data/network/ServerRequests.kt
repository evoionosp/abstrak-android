package org.evoionosp.abstrak.data.network

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import org.evoionosp.abstrak.data.diagnostics.causeClasses
import org.evoionosp.abstrak.domain.connectivity.ConnectivityObserver
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import retrofit2.HttpException
import timber.log.Timber

/**
 * Runs a repository's requests to the server off the caller's thread, only while the device is online, and says how
 * each went. A failure is logged once, as what the request was for: a warning or an error where nothing expects it,
 * at debug where the app handles it.
 */
internal class ServerRequests(
    private val connectivityObserver: ConnectivityObserver,
    private val ioDispatcher: CoroutineDispatcher,
) {
    /**
     * [request] asks the server, and keeps its answer; [what] names it in the log. [errorFor] says what an HTTP status
     * means for it. [onFailure] hears of one that failed on its way, with a word on the cause.
     */
    suspend fun <T> run(
        what: String,
        errorFor: (status: Int) -> CatalogError = ::catalogErrorFor,
        onFailure: (error: CatalogError, cause: String) -> Unit = { _, _ -> },
        request: suspend () -> DomainResult<T>,
    ): DomainResult<T> =
        withContext(ioDispatcher) {
            if (!connectivityObserver.isConnected()) {
                return@withContext DomainResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE)
            }
            try {
                request()
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: HttpException) {
                val error = errorFor(exception.code())
                if (error == CatalogError.UNKNOWN) {
                    Timber.w("%s failed with HTTP %d", what, exception.code())
                } else {
                    Timber.d("%s failed with HTTP %d", what, exception.code())
                }
                onFailure(error, "HTTP ${exception.code()}")
                DomainResult.Failure(error)
            } catch (exception: IOException) {
                Timber.d("%s failed: no connection (%s)", what, exception.causeClasses())
                val error = exception.toCatalogError()
                onFailure(error, exception.causeClasses())
                DomainResult.Failure(error)
            } catch (exception: Exception) {
                Timber.e(exception, "%s failed", what)
                onFailure(CatalogError.UNKNOWN, exception.causeClasses())
                DomainResult.Failure(CatalogError.UNKNOWN)
            }
        }
}

internal fun catalogErrorFor(status: Int): CatalogError =
    if (status == HTTP_UNAUTHORIZED || status == HTTP_FORBIDDEN) CatalogError.AUTH else CatalogError.UNKNOWN

internal const val HTTP_UNAUTHORIZED = 401
internal const val HTTP_FORBIDDEN = 403
internal const val HTTP_NOT_FOUND = 404
