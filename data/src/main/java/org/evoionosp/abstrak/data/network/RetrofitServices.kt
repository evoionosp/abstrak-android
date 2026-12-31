package org.evoionosp.abstrak.data.network

import okhttp3.Call
import retrofit2.Converter
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

/** [service] for each server, made when it's first asked for and kept; its requests go through [calls]. */
internal class RetrofitServices<T : Any>(
    private val service: Class<T>,
    private val calls: Call.Factory,
    private vararg val converters: Converter.Factory = arrayOf(GsonConverterFactory.create()),
) {
    private val services = HashMap<String, T>()

    @Synchronized
    fun forServer(baseUrl: String): T =
        services.getOrPut(UrlUtils.normalizeBaseUrl(baseUrl)) {
            Retrofit
                .Builder()
                .baseUrl(UrlUtils.normalizeBaseUrl(baseUrl))
                .callFactory(calls)
                .apply { converters.forEach(::addConverterFactory) }
                .build()
                .create(service)
        }
}
