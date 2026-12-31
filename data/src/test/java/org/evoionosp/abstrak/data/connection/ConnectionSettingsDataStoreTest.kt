package org.evoionosp.abstrak.data.connection
import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.google.gson.Gson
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
import org.evoionosp.abstrak.domain.connection.model.ServerRequestHeader
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import timber.log.Timber

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ConnectionSettingsDataStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val defaultUserAgent = "TestAgent/1.0"

    private fun preferences(): SharedPreferences = context.getSharedPreferences("test_connection_store", Context.MODE_PRIVATE)

    private fun newStore(
        ioDispatcher: CoroutineDispatcher = Dispatchers.Unconfined,
        preferences: SharedPreferences = preferences(),
    ) = ConnectionSettingsDataStore(preferences, ioDispatcher, Gson(), defaultUserAgent)

    @After
    fun tearDown() {
        preferences().edit().clear().commit()
    }

    @Test
    fun `each connection setting changed leaves a breadcrumb that never quotes a value`() =
        runTest {
            val logged = CapturingTree().also(Timber::plant)
            try {
                val store = newStore()
                store.setBypassSsl(true)
                store.setClientCertificateAlias("Home server key")
                store.setClientCertificateAlias(null)
                store.updateCustomHeaders { listOf(ServerRequestHeader("X-Api-Key", "secret-value")) }
                store.setUserAgent("MyAgent/2.0")
                store.resetUserAgent()
                assertEquals(
                    listOf(
                        "Self-signed certificates trusted: on",
                        "Client certificate chosen",
                        "Client certificate removed",
                        "Custom headers set: 1",
                        "User agent changed",
                        "User agent reset",
                    ),
                    logged.entries.map { it.message },
                )
            } finally {
                Timber.uproot(logged)
            }
        }

    @Test
    fun `fresh store reports defaults`() =
        runTest {
            newStore().settings.test {
                val settings = awaitItem()
                assertTrue(settings.customHeaders.isEmpty())
                assertFalse(settings.bypassSsl)
                assertNull(settings.clientCertificateAlias)
                assertEquals(defaultUserAgent, settings.userAgent)
            }
        }

    @Test
    fun `setters persist and survive a new store instance`() =
        runTest {
            val store = newStore()
            store.updateCustomHeaders { listOf(ServerRequestHeader("X-Key", "v")) }
            store.setBypassSsl(true)
            store.setClientCertificateAlias("alias-1")
            store.setUserAgent("CustomAgent/2.0")
            newStore().settings.test {
                val settings = awaitItem()
                assertEquals(1, settings.customHeaders.size)
                assertEquals("X-Key", settings.customHeaders[0].name)
                assertTrue(settings.bypassSsl)
                assertEquals("alias-1", settings.clientCertificateAlias)
                assertEquals("CustomAgent/2.0", settings.userAgent)
            }
        }

    @Test
    fun `custom headers are sanitized before persisting`() =
        runTest {
            newStore().updateCustomHeaders {
                listOf(
                    ServerRequestHeader("X-Key", "first"),
                    ServerRequestHeader("X-Key", "second"),
                    ServerRequestHeader("  ", "v"),
                )
            }
            newStore().settings.test {
                val headers = awaitItem().customHeaders
                assertEquals(1, headers.size)
                assertEquals("first", headers[0].value)
            }
        }

    @Test
    fun `new and legacy non-ASCII header values are omitted without changing their credentials`() =
        runTest {
            val headers = listOf(ServerRequestHeader("X-Key", "abcdefé"), ServerRequestHeader("X-Valid", "ok"))
            val json = Gson().toJson(headers)
            preferences().edit().putString("custom_headers", json).commit()
            newStore().settings.test {
                assertEquals(listOf("X-Valid"), awaitItem().customHeaders.map { it.name })
            }
            newStore().updateCustomHeaders { headers }
            newStore().settings.test {
                assertEquals(listOf("X-Valid"), awaitItem().customHeaders.map { it.name })
            }
            assertFalse("abcdefé" in preferences().getString("custom_headers", "").orEmpty())
        }

    @Test
    fun `a legacy invalid user agent falls back to the default`() =
        runTest {
            preferences().edit().putString("user_agent", "Agent-é").commit()
            newStore().settings.test { assertEquals(defaultUserAgent, awaitItem().userAgent) }
        }

    @Test
    fun `legacy validation preserves valid header values and duplicate ordering`() =
        runTest {
            val headers = listOf(ServerRequestHeader("X-Key", "first\tpart"), ServerRequestHeader("X-Key", "second"))
            preferences().edit().putString("custom_headers", Gson().toJson(headers)).commit()
            newStore().settings.test {
                assertEquals(headers, awaitItem().customHeaders)
            }
        }

    @Test
    fun `blank user agent falls back to default`() =
        runTest {
            val store = newStore()
            store.setUserAgent("   ")
            store.settings.test {
                assertEquals(defaultUserAgent, awaitItem().userAgent)
            }
        }

    @Test
    fun `resetUserAgent restores default`() =
        runTest {
            val store = newStore()
            store.setUserAgent("CustomAgent/2.0")
            store.resetUserAgent()
            store.settings.test {
                assertEquals(defaultUserAgent, awaitItem().userAgent)
            }
        }

    @Test
    fun `blank alias clears the stored alias`() =
        runTest {
            val store = newStore()
            store.setClientCertificateAlias("alias-1")
            store.setClientCertificateAlias("  ")
            store.settings.test {
                assertNull(awaitItem().clientCertificateAlias)
            }
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `changes are written off the caller's thread, one after another, and none is lost`() =
        runTest {
            val store = newStore(ioDispatcher = StandardTestDispatcher(testScheduler))
            listOf("X-First", "X-Second").forEach { name ->
                launch(UnconfinedTestDispatcher(testScheduler)) {
                    store.updateCustomHeaders { it + ServerRequestHeader(name, "v") }
                }
            }
            launch(UnconfinedTestDispatcher(testScheduler)) { store.setBypassSsl(true) }
            assertEquals(emptyMap<String, Any?>(), preferences().all)
            advanceUntilIdle()
            listOf(store, newStore()).forEach {
                val settings = it.settings.first()
                assertEquals(listOf("X-First", "X-Second"), settings.customHeaders.map { header -> header.name })
                assertTrue(settings.bypassSsl)
            }
        }

    @Test
    fun `a change that can't be written leaves a warning`() =
        runTest {
            val logged = CapturingTree().also(Timber::plant)
            try {
                newStore(preferences = UnwritablePreferences(preferences())).setBypassSsl(true)
                assertEquals(
                    listOf("A connection setting couldn't be written: it's lost when the app ends"),
                    logged.entries.filter { it.priority == Log.WARN }.map { it.message },
                )
            } finally {
                Timber.uproot(logged)
            }
        }
}
