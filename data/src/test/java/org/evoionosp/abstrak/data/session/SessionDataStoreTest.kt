package org.evoionosp.abstrak.data.session
import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import java.util.Base64
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.data.test.CapturingTree
import org.evoionosp.abstrak.data.test.UnwritablePreferences
import org.evoionosp.abstrak.domain.session.LoginSession
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import timber.log.Timber

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SessionDataStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun preferences(): SharedPreferences = context.getSharedPreferences("test_session_store", Context.MODE_PRIVATE)

    private fun newStore(
        ioDispatcher: CoroutineDispatcher = Dispatchers.Unconfined,
        preferences: SharedPreferences = preferences(),
    ) = SessionDataStore(preferences, ioDispatcher)

    @After
    fun tearDown() {
        preferences().edit().clear().commit()
    }

    @Test
    fun `each change of session leaves a breadcrumb, with no username or token`() =
        runTest {
            val logged = CapturingTree().also(Timber::plant)
            try {
                val store = newStore()
                val first = store.saveSession(session(accessToken = "first"))
                val second = session(accessToken = "second")
                store.replaceSessionIfCurrent(expected = first, session = second)
                store.replaceSessionIfCurrent(expected = first, session = session(accessToken = "late"))
                store.clearSessionIfCurrent(store.session.first()!!)
                store.saveSession(session(accessToken = "third"))
                store.clearSession()
                val breadcrumbs = logged.entries.map { it.message }
                assertEquals(
                    listOf("Signed in", "Session refreshed", "Session expired: it couldn't be refreshed", "Signed in", "Signed out"),
                    breadcrumbs,
                )
                assertTrue(logged.entries.all { it.priority == Log.INFO })
            } finally {
                Timber.uproot(logged)
            }
        }

    private fun session(accessToken: String) =
        LoginSession(accessToken = accessToken, refreshToken = "refresh", userId = "user1", username = "shubh", baseUrl = "https://host")

    @Test
    fun `saveSession persists tokens and derives expiry from the jwt`() =
        runTest {
            val store = newStore()
            val expiry = 1_999_999_999L
            val session =
                LoginSession(
                    accessToken = jwt(expiresAt = expiry),
                    refreshToken = "refresh",
                    userId = "user1",
                    username = "shubh",
                    baseUrl = "https://host",
                )
            val stored = store.saveSession(session)
            assertEquals(expiry, stored.accessTokenExpiresAtEpochSeconds)
            newStore().session.test {
                assertEquals(stored, awaitItem())
            }
        }

    @Test
    fun `the sign-in id is kept with the session and goes with it`() =
        runTest {
            val store = newStore()
            store.saveSession(
                LoginSession(
                    accessToken = "opaque",
                    refreshToken = "refresh",
                    userId = "user1",
                    username = "shubh",
                    baseUrl = "https://host",
                    signInId = "sign-in-1",
                ),
            )
            assertEquals("sign-in-1", newStore().session.first()?.signInId)
            store.clearSession()
            store.saveSession(LoginSession("opaque-2", null, "user1", "shubh", "https://host"))
            assertEquals("", newStore().session.first()?.signInId)
        }

    @Test
    fun `saveSession stores opaque tokens without expiry`() =
        runTest {
            val store = newStore()
            val session =
                LoginSession(
                    accessToken = "opaque-token",
                    refreshToken = null,
                    userId = null,
                    username = "shubh",
                    baseUrl = "https://host",
                )
            val stored = store.saveSession(session)
            assertNull(stored.accessTokenExpiresAtEpochSeconds)
            newStore().session.test {
                val restored = awaitItem()
                assertEquals("opaque-token", restored?.accessToken)
                assertNull(restored?.refreshToken)
            }
        }

    @Test
    fun `session flow emits updates and null after clear`() =
        runTest {
            val store = newStore()
            store.session.test {
                assertNull(awaitItem())
                val stored = store.saveSession(session())
                assertEquals(stored, awaitItem())
                store.clearSession()
                assertNull(awaitItem())
            }
        }

    @Test
    fun `clearSession preserves the last server url`() =
        runTest {
            val store = newStore()
            store.saveSession(session())
            store.clearSession()
            store.lastServerUrl.test {
                assertEquals("https://host", awaitItem())
            }
            newStore().session.test {
                assertNull(awaitItem())
            }
        }

    @Test
    fun `structurally invalid sessions are not restored`() =
        runTest {
            val store = newStore()
            store.saveSession(session().copy(baseUrl = ""))
            newStore().session.test {
                assertNull(awaitItem())
            }
        }

    @Test
    fun `replacing the session only happens while the expected one is still stored`() =
        runTest {
            val store = newStore()
            val first = store.saveSession(session())
            val other = session().copy(userId = "user2", accessToken = "other")
            store.saveSession(other)
            assertEquals(false, store.replaceSessionIfCurrent(expected = first, session = first.copy(accessToken = "late")))
            assertEquals("other", newStore().session.first()?.accessToken)
            assertEquals(false, store.clearSessionIfCurrent(first))
            assertEquals("other", store.session.first()?.accessToken)
        }

    @Test
    fun `the data owner outlasts an expired session and goes with a logout`() =
        runTest {
            val store = newStore()
            store.saveSession(session())
            store.clearSession()
            assertEquals(session().accountKey, newStore().dataOwner())
            store.clearDataOwner()
            assertNull(newStore().dataOwner())
        }

    private fun session(): LoginSession =
        LoginSession(
            accessToken = "opaque-token",
            refreshToken = "refresh",
            userId = "user1",
            username = "shubh",
            baseUrl = "https://host",
        )

    private fun jwt(expiresAt: Long): String {
        val payload =
            Base64.getUrlEncoder().withoutPadding().encodeToString(
                """{"exp": $expiresAt}""".toByteArray(Charsets.UTF_8),
            )
        return "eyJhbGciOiJIUzI1NiJ9.$payload.sig"
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `a session is written off the caller's thread, and whole though the caller is cancelled meanwhile`() =
        runTest {
            val store = newStore(ioDispatcher = StandardTestDispatcher(testScheduler))
            val rotation = launch(UnconfinedTestDispatcher(testScheduler)) { store.saveSession(session(accessToken = "rotated")) }
            assertEquals(emptyMap<String, Any?>(), preferences().all)
            rotation.cancel()
            advanceUntilIdle()
            assertEquals("rotated", store.session.first()?.accessToken)
            assertEquals("rotated", newStore().session.first()?.accessToken)
        }

    @Test
    fun `a session that can't be written leaves a warning, and stays until the app ends`() =
        runTest {
            val logged = CapturingTree().also(Timber::plant)
            try {
                val store = newStore(preferences = UnwritablePreferences(preferences()))
                store.saveSession(session(accessToken = "unsaved"))
                assertEquals("unsaved", store.session.first()?.accessToken)
                assertEquals(
                    listOf("The session couldn't be written: its change is lost when the app ends"),
                    logged.entries.filter { it.priority == Log.WARN }.map { it.message },
                )
            } finally {
                Timber.uproot(logged)
            }
        }
}
