package org.evoionosp.abstrak.domain.server.localnetwork

/**
 * The device's own addresses on the networks local network protection covers ([LocalNetwork]): none on a network whose
 * traffic goes through a proxy, which Android leaves alone.
 */
fun interface DeviceNetworks {
    fun ownAddresses(): List<InterfaceAddress>
}
