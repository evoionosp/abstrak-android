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
class SystemHostResolver internal constructor(
    private val ioDispatcher: CoroutineDispatcher,
    private val lookup: (String) -> Array<InetAddress>,
) : HostResolver {
    @Inject
    constructor(
        @Named("io") ioDispatcher: CoroutineDispatcher,
    ) : this(ioDispatcher, InetAddress::getAllByName)

    override suspend fun resolve(host: String): List<IpAddress> =
        withContext(ioDispatcher) {
            try {
                lookup(host).mapNotNull { IpAddress.of(it.address) }
            } catch (_: UnknownHostException) {
                emptyList()
            }
        }
}
