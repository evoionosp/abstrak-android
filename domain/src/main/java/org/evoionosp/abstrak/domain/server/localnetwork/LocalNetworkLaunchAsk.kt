package org.evoionosp.abstrak.domain.server.localnetwork
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import org.evoionosp.abstrak.domain.session.SessionStore

/**
 * Whether a launch asks for local network access: only signed in to a server on the local network, without access,
 * while Android still shows its dialog, and once until access was held again, as after an update to a build that needs
 * it, or a revoke. Never before a sign-in, whose server check asks for itself, and never for a server elsewhere.
 */
class LocalNetworkLaunchAsk
    @Inject
    constructor(
        private val access: LocalNetworkAccess,
        private val sessionStore: SessionStore,
        private val hosts: LocalNetworkHosts,
    ) {
        suspend fun isDue(): Boolean {
            if (!access.mayAskAtLaunch() || access.androidWontAsk.first()) return false
            val server = sessionStore.session.first()?.baseUrl ?: return false
            return hosts.isLocalServer(server)
        }

        suspend fun onAsked() {
            access.onAskedAtLaunch()
        }
    }
