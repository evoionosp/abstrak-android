package org.evoionosp.abstrak.domain.session
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

interface SessionStore {
    val session: Flow<LoginSession?>
    val lastServerUrl: Flow<String?>

    suspend fun saveSession(session: LoginSession): LoginSession

    suspend fun clearSession()

    /**
     * Saves [session] in place of [expected] only while [expected] is still the stored session, so
     * a token refresh that finishes after a logout or another sign-in can't put its old session
     * back. Returns whether it saved. Implementations make the check and the write one step.
     */
    suspend fun replaceSessionIfCurrent(
        expected: LoginSession,
        session: LoginSession,
    ): Boolean {
        if (this.session.first() != expected) return false
        saveSession(session)
        return true
    }

    /** Clears the session only while [expected] is still the stored one; see [replaceSessionIfCurrent]. */
    suspend fun clearSessionIfCurrent(expected: LoginSession): Boolean {
        if (session.first() != expected) return false
        clearSession()
        return true
    }
}
