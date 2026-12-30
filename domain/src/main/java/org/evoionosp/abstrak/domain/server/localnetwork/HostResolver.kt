package org.evoionosp.abstrak.domain.server.localnetwork

/** The addresses a host name resolves to, as the HTTP clients resolve it; none when it doesn't resolve. Main-safe. */
fun interface HostResolver {
    suspend fun resolve(host: String): List<IpAddress>
}
