package org.evoionosp.abstrak.data.auth.remote.api
import javax.inject.Inject
import javax.inject.Singleton
import org.evoionosp.abstrak.data.network.ManagedOkHttpClients
import org.evoionosp.abstrak.data.network.RetrofitServices

@Singleton
class LoginServiceFactory
    @Inject
    constructor(
        httpClients: ManagedOkHttpClients,
    ) {
        private val services = RetrofitServices(LoginApiService::class.java, httpClients.authCallFactory)

        fun create(baseUrl: String): LoginApiService = services.forServer(baseUrl)
    }
