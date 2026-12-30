package org.evoionosp.abstrak.data.network
import java.net.InetAddress
import java.net.UnknownHostException
import javax.inject.Inject
import javax.inject.Named
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import org.evoionosp.abstrak.domain.server.localnetwork.HostResolver
import org.evoionosp.abstrak.domain.server.localnetwork.IpAddress

/** Resolves a host name through the system's resolver, as the HTTP clients do. */
class SystemHostResolver
    @Inject
    constructor(
        @param:Named("io") private val ioDispatcher: CoroutineDispatcher,
    ) : HostResolver {
        override suspend fun resolve(host: String): List<IpAddress> =
            withContext(ioDispatcher) {
                try {
                    InetAddress.getAllByName(host).mapNotNull { IpAddress.of(it.address) }
                } catch (_: UnknownHostException) {
                    emptyList()
                }
            }
    }
