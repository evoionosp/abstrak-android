package org.evoionosp.abstrak.domain.server.localnetwork
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * Whether the app may reach devices on the local network ([LocalNetwork]). Android 17 asks the user for it, as a
 * permission; earlier versions let every app. Without it, a request to a server on the local network is refused at once
 * instead of being dropped by the system after the connect limit, and doesn't count the server as out of reach.
 */
interface LocalNetworkAccess {
    /** Whether access is granted, as last read: [recheck] when the user may have changed it. */
    val granted: StateFlow<Boolean>

    /** Whether the latest request to the server was refused for the want of access. */
    val refusing: StateFlow<Boolean>

    /**
     * Whether Android won't show its dialog again, as its last answer said: only the app's settings grant access then.
     * Kept across restarts, and forgotten once access is granted or Android would ask again.
     */
    val androidWontAsk: Flow<Boolean>

    /** Reads whether access is granted again: after Android's dialog answered, or when the app is back on screen. */
    fun recheck()

    suspend fun setAndroidWontAsk(wontAsk: Boolean)

    /**
     * Whether a launch may ask for access: Android has the permission, access is missing, and no launch asked since
     * access was last granted.
     */
    suspend fun mayAskAtLaunch(): Boolean

    /** Records that a launch asked: none does again until access is granted and taken away. */
    suspend fun onAskedAtLaunch()
}
