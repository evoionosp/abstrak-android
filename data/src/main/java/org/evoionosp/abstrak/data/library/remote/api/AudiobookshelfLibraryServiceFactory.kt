package org.evoionosp.abstrak.data.library.remote.api
import javax.inject.Inject
import javax.inject.Singleton
import org.evoionosp.abstrak.data.network.ManagedOkHttpClients
import org.evoionosp.abstrak.data.network.RetrofitServices

@Singleton
class AudiobookshelfLibraryServiceFactory
    @Inject
    constructor(
        httpClients: ManagedOkHttpClients,
    ) {
        private val services = RetrofitServices(AudiobookshelfLibraryApiService::class.java, httpClients.apiCallFactory)

        fun create(baseUrl: String): AudiobookshelfLibraryApiService = services.forServer(baseUrl)
    }
