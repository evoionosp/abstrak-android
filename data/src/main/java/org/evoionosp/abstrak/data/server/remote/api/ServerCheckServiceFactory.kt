package org.evoionosp.abstrak.data.server.remote.api
import javax.inject.Inject
import javax.inject.Singleton
import org.evoionosp.abstrak.data.network.ManagedOkHttpClients
import org.evoionosp.abstrak.data.network.RetrofitServices
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.converter.scalars.ScalarsConverterFactory

@Singleton
class ServerCheckServiceFactory
    @Inject
    constructor(
        httpClients: ManagedOkHttpClients,
    ) {
        private val services =
            RetrofitServices(
                ServerCheckApiService::class.java,
                httpClients.authCallFactory,
                ScalarsConverterFactory.create(),
                GsonConverterFactory.create(),
            )

        fun create(baseUrl: String): ServerCheckApiService = services.forServer(baseUrl)
    }
