package org.evoionosp.abstrak.data.server.remote.api
import org.evoionosp.abstrak.data.server.remote.dto.ServerPingResponseDto
import org.evoionosp.abstrak.data.server.remote.dto.ServerStatusResponseDto
import retrofit2.Response
import retrofit2.http.GET

interface ServerCheckApiService {
    @GET("ping")
    suspend fun ping(): ServerPingResponseDto

    @GET("status")
    suspend fun status(): ServerStatusResponseDto

    @GET("healthcheck")
    suspend fun healthCheck(): Response<String>
}
