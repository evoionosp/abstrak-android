package org.evoionosp.abstrak.domain.session
import kotlinx.coroutines.flow.Flow

interface SessionStore {
    val session: Flow<LoginSession?>
    val lastServerUrl: Flow<String?>

    suspend fun saveSession(session: LoginSession): LoginSession

    suspend fun clearSession()

    /**
     * Saves [session] only while [expected] is still stored, so a late refresh can't bring back a replaced session.
     * Returns whether it saved; implementations make the check and the write one step.
     */
    suspend fun replaceSessionIfCurrent(
        expected: LoginSession,
        session: LoginSession,
    ): Boolean

    /**
     * The account the local data belongs to, the last one signed in; it outlasts an expired session.
     * Null once a logout removed it.
     */
    suspend fun dataOwner(): String?

    /** Forgets [dataOwner], once its data is gone. */
    suspend fun clearDataOwner()

    /** Clears the session only while [expected] is still the stored one; see [replaceSessionIfCurrent]. */
    suspend fun clearSessionIfCurrent(expected: LoginSession): Boolean
}
