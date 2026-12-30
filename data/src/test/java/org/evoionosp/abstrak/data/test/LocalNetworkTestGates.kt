package org.evoionosp.abstrak.data.test
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.evoionosp.abstrak.data.connectivity.LocalNetworkGate
import org.evoionosp.abstrak.domain.server.localnetwork.DeviceNetworks
import org.evoionosp.abstrak.domain.server.localnetwork.InterfaceAddress
import org.evoionosp.abstrak.domain.server.localnetwork.IpAddress
import org.evoionosp.abstrak.domain.server.localnetwork.LocalNetworkHosts

/** A gate as on Android 16 and earlier, which have no local network permission: it turns nothing away. */
fun openLocalNetworkGate(): LocalNetworkGate = localNetworkGate(permissionExists = false, granted = { true })

/**
 * A gate on a phone on Wi-Fi, at 192.168.1.23/24, where every host name resolves to [serverAddress], by default a
 * server beside it, and an IP address is judged as it is. [granted] is local network access as the user left it, and
 * [store] keeps Android's answers: gates made with the same one stand for the app's launches, one after the other.
 */
fun localNetworkGate(
    permissionExists: Boolean = true,
    granted: () -> Boolean,
    serverAddress: () -> String = { "192.168.1.10" },
    store: DataStore<Preferences> = localNetworkStore(),
): LocalNetworkGate =
    LocalNetworkGate(
        permissionExists = permissionExists,
        isGrantedNow = granted,
        hosts =
            LocalNetworkHosts(DeviceNetworks { listOf(InterfaceAddress(IpAddress.parse("192.168.1.23")!!, 24)) }) {
                listOf(IpAddress.parse(serverAddress())!!)
            },
        store = store,
        appScope = CoroutineScope(Dispatchers.Unconfined),
    )

/** A store of Android's local network answers, in a file of its own. */
fun localNetworkStore(): DataStore<Preferences> {
    val file = File.createTempFile("local_network", ".preferences_pb").apply { delete() }
    file.deleteOnExit()
    return PreferenceDataStoreFactory.create(scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)) { file }
}
