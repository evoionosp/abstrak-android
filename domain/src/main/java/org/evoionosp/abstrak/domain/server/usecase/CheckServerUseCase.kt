package org.evoionosp.abstrak.domain.server.usecase
import javax.inject.Inject
import org.evoionosp.abstrak.domain.server.model.ServerCheckResult
import org.evoionosp.abstrak.domain.server.model.ServerError
import org.evoionosp.abstrak.domain.server.model.ServerStatus
import org.evoionosp.abstrak.domain.server.repository.ServerRepository

/** Whether an address has a server to sign in to: it answers a ping, says what it is, and is healthy. */
class CheckServerUseCase
    @Inject
    constructor(
        private val repository: ServerRepository,
    ) {
        /** What the server is, or the first of the three that failed. */
        suspend operator fun invoke(baseUrl: String): ServerCheckResult<ServerStatus> {
            val ping = repository.ping(baseUrl).orFailure(ServerError.PING_FAILED)
            if (ping is ServerCheckResult.Failure) return ping
            val status = repository.getStatus(baseUrl)
            if (status is ServerCheckResult.Failure) return status
            val health = repository.healthCheck(baseUrl).orFailure(ServerError.HEALTHCHECK_FAILED)
            return if (health is ServerCheckResult.Failure) health else status
        }

        /** An answer of no is [error]. */
        private fun ServerCheckResult<Boolean>.orFailure(error: ServerError): ServerCheckResult<Boolean> =
            if (this is ServerCheckResult.Success && !data) ServerCheckResult.Failure(error) else this
    }
