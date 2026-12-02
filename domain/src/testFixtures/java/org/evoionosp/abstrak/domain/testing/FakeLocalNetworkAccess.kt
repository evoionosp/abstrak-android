package org.evoionosp.abstrak.domain.testing
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.evoionosp.abstrak.domain.server.localnetwork.LocalNetworkAccess

/**
 * Local network access as a test sets it: [permission] is what the user left it at, which [recheck] reads; [refuse]
 * stands for a request to the server turned away. Like the app's, it forgets Android's answers once access is granted.
 */
class FakeLocalNetworkAccess(
    granted: Boolean = true,
    var mayAskAtLaunch: Boolean = false,
    androidWontAsk: Boolean = false,
) : LocalNetworkAccess {
    private val grantedState = MutableStateFlow(granted)
    private val refusingState = MutableStateFlow(false)
    private val wontAskState = MutableStateFlow(androidWontAsk)
    override val granted: StateFlow<Boolean> = grantedState
    override val refusing: StateFlow<Boolean> = refusingState
    override val androidWontAsk: Flow<Boolean> = wontAskState
    var permission: Boolean = granted
    var rechecks = 0
        private set
    var askedAtLaunch = false
        private set

    override fun recheck() {
        rechecks += 1
        grantedState.value = permission
        if (permission) {
            refusingState.value = false
            wontAskState.value = false
        }
    }

    fun refuse() {
        refusingState.value = true
    }

    override suspend fun setAndroidWontAsk(wontAsk: Boolean) {
        wontAskState.value = wontAsk
    }

    override suspend fun mayAskAtLaunch(): Boolean = mayAskAtLaunch

    override suspend fun onAskedAtLaunch() {
        askedAtLaunch = true
        mayAskAtLaunch = false
    }
}
