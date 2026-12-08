package org.evoionosp.abstrak.data.session
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.evoionosp.abstrak.data.auth.JwtExpiry
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.SessionStore
import timber.log.Timber

class SessionDataStore(
    private val preferences: SharedPreferences,
) : SessionStore {
    private object Keys {
        const val ACCESS_TOKEN = "access_token"
        const val REFRESH_TOKEN = "refresh_token"
        const val ACCESS_TOKEN_EXPIRES_AT = "access_token_expires_at"
        const val USER_ID = "user_id"
        const val USERNAME = "username"
        const val BASE_URL = "base_url"
        const val SIGN_IN_ID = "sign_in_id"
        const val LAST_SERVER_URL = "last_server_url"

        /** Kept through clearSession, like the last server: see SessionStore.dataOwner. */
        const val DATA_OWNER = "data_owner"
    }

    private val sessionKeys =
        listOf(
            Keys.ACCESS_TOKEN,
            Keys.REFRESH_TOKEN,
            Keys.ACCESS_TOKEN_EXPIRES_AT,
            Keys.USER_ID,
            Keys.USERNAME,
            Keys.BASE_URL,
            Keys.SIGN_IN_ID,
        )
    private val sessionState by lazy { MutableStateFlow(readSession()) }
    private val lastServerUrlState by lazy { MutableStateFlow(readLastServerUrl()) }
    override val session: Flow<LoginSession?> = sessionState.asStateFlow()
    override val lastServerUrl: Flow<String?> = lastServerUrlState.asStateFlow()

    /** Every write takes this, so a compare-and-write ([replaceSessionIfCurrent]) is one step. */
    private val writeLock = Mutex()

    // The breadcrumbs name each change by its one caller: signing in saves, a logout clears, and only
    // SessionRefreshCoordinator replaces the session or clears it when it compares first.
    override suspend fun saveSession(session: LoginSession): LoginSession =
        writeLock.withLock { write(session) }.also { Timber.i("Signed in") }

    override suspend fun clearSession() {
        writeLock.withLock { erase() }
        Timber.i("Signed out")
    }

    override suspend fun replaceSessionIfCurrent(
        expected: LoginSession,
        session: LoginSession,
    ): Boolean =
        writeLock
            .withLock {
                if (sessionState.value != expected) return@withLock false
                write(session)
                true
            }.also { replaced -> if (replaced) Timber.i("Session refreshed") }

    // A session saved before the owner was recorded owns the data already there.
    override suspend fun dataOwner(): String? =
        preferences.getString(Keys.DATA_OWNER, null) ?: sessionState.value?.accountKey

    override suspend fun clearDataOwner() {
        writeLock.withLock { preferences.edit(commit = true) { remove(Keys.DATA_OWNER) } }
    }

    override suspend fun clearSessionIfCurrent(expected: LoginSession): Boolean =
        writeLock
            .withLock {
                if (sessionState.value != expected) return@withLock false
                erase()
                true
            }.also { cleared -> if (cleared) Timber.i("Session expired: it couldn't be refreshed") }

    private fun write(session: LoginSession): LoginSession {
        val stored =
            session.copy(
                accessTokenExpiresAtEpochSeconds =
                    JwtExpiry.expiresAtEpochSeconds(
                        session.accessToken,
                    ),
            )
        preferences.edit(commit = true) {
            putString(Keys.ACCESS_TOKEN, stored.accessToken)
            putString(Keys.USERNAME, stored.username)
            putString(Keys.BASE_URL, stored.baseUrl)
            putOptional(Keys.REFRESH_TOKEN, stored.refreshToken)
            putOptional(Keys.USER_ID, stored.userId)
            putOptional(Keys.ACCESS_TOKEN_EXPIRES_AT, stored.accessTokenExpiresAtEpochSeconds)
            putOptional(Keys.SIGN_IN_ID, stored.signInId)
            putOptional(Keys.LAST_SERVER_URL, stored.baseUrl)
            putString(Keys.DATA_OWNER, stored.accountKey)
        }
        sessionState.value = stored
        lastServerUrlState.value = stored.baseUrl.takeIf { it.isNotBlank() }
        return stored
    }

    private fun erase() {
        preferences.edit(commit = true) {
            sessionKeys.forEach(::remove)
        }
        sessionState.value = null
    }

    private fun readSession(): LoginSession? {
        val accessToken = preferences.getString(Keys.ACCESS_TOKEN, null).orEmpty()
        val session =
            LoginSession(
                accessToken = accessToken,
                refreshToken = preferences.getString(Keys.REFRESH_TOKEN, null),
                userId = preferences.getString(Keys.USER_ID, null),
                username = preferences.getString(Keys.USERNAME, null).orEmpty(),
                baseUrl = preferences.getString(Keys.BASE_URL, null).orEmpty(),
                accessTokenExpiresAtEpochSeconds =
                    readExpiry()
                        ?: accessToken
                            .takeIf { it.isNotBlank() }
                            ?.let { JwtExpiry.expiresAtEpochSeconds(it) },
                signInId = preferences.getString(Keys.SIGN_IN_ID, null).orEmpty(),
            )
        return session.takeIf { it.isValid() }
    }

    private fun readLastServerUrl(): String? =
        preferences.getString(Keys.LAST_SERVER_URL, null)
            ?: preferences.getString(Keys.BASE_URL, null)

    private fun readExpiry(): Long? =
        preferences
            .getLong(Keys.ACCESS_TOKEN_EXPIRES_AT, NO_EXPIRY)
            .takeIf { it != NO_EXPIRY }

    private fun SharedPreferences.Editor.putOptional(
        key: String,
        value: String?,
    ) {
        if (value.isNullOrBlank()) {
            remove(key)
        } else {
            putString(key, value)
        }
    }

    private fun SharedPreferences.Editor.putOptional(
        key: String,
        value: Long?,
    ) {
        if (value == null) {
            remove(key)
        } else {
            putLong(key, value)
        }
    }

    private companion object {
        const val NO_EXPIRY = -1L
    }
}
