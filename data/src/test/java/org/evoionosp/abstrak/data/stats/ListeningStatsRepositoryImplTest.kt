package org.evoionosp.abstrak.data.stats

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.google.gson.JsonParser
import java.time.LocalDate
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookEntity
import org.evoionosp.abstrak.data.audiobook.local.entity.BookProgressEntity
import org.evoionosp.abstrak.data.library.local.db.AbstrakDatabase
import org.evoionosp.abstrak.data.library.remote.api.AudiobookshelfLibraryServiceFactory
import org.evoionosp.abstrak.data.stats.local.ListeningSessionStoreImpl
import org.evoionosp.abstrak.data.stats.local.ListeningStatsStore
import org.evoionosp.abstrak.data.stats.local.StoredListening
import org.evoionosp.abstrak.data.stats.remote.mapper.ListeningDevice
import org.evoionosp.abstrak.data.stats.repository.ListeningStatsRepositoryImpl
import org.evoionosp.abstrak.data.test.DEAD_URL
import org.evoionosp.abstrak.data.test.FakeConnectivityObserver
import org.evoionosp.abstrak.data.test.MockWebServerRule
import org.evoionosp.abstrak.data.test.TestDatabase
import org.evoionosp.abstrak.data.test.testManagedClients
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.session.AccountDataLock
import org.evoionosp.abstrak.domain.stats.model.ListeningHistory
import org.evoionosp.abstrak.domain.stats.model.ListeningSession
import org.evoionosp.abstrak.domain.stats.model.ListeningStats
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ListeningStatsRepositoryImplTest {
    @get:Rule
    val serverRule = MockWebServerRule()

    @get:Rule
    val files = TemporaryFolder()

    private val testDispatcher = StandardTestDispatcher()
    private val connectivity = FakeConnectivityObserver()
    private lateinit var database: AbstrakDatabase

    /** Whether the access token a request went out with still speaks for the signed-in account. */
    private var owned = true

    @Before
    fun setUp() {
        database = TestDatabase.create()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `the server's answer is kept on the device, with the books finished from the device's own records`() =
        runTest(testDispatcher) {
            val repository = repository()
            assertNull(repository.observeHistory().first())
            serverRule.enqueueJson(200, """{"totalTime": 7260.4, "days": {"2026-12-28": 2100.6, "2026-12-29": 5040}, "today": 5040}""")
            assertEquals(DomainResult.Success(Unit), repository.refreshHistory(serverRule.baseUrl(), "token"))
            val history =
                ListeningHistory(
                    itemsFinished = 0,
                    daysListened = 2,
                    totalSeconds = 7_260L,
                    secondsByDay = mapOf(LocalDate.of(2026, 12, 28) to 2_101L, LocalDate.of(2026, 12, 29) to 5_040L),
                    readAtMillis = NOW,
                )
            assertEquals(history, repository.observeHistory().first())
            val request = serverRule.takeRequest()
            assertEquals("GET /api/me/listening-stats", "${request.method} ${request.path}")
            assertEquals("Bearer token", request.getHeader("Authorization"))
            database.bookProgressDao().upsertAll(
                listOf(record("book-1", isFinished = true), record("book-2", isFinished = false), record("book-3", isFinished = true)),
            )
            assertEquals(history.copy(itemsFinished = 2), repository.observeHistory().first())
        }

    @Test
    fun `every day is counted, and the last year's are kept`() =
        runTest(testDispatcher) {
            val repository = repository()
            val today = LocalDate.of(2026, 12, 29)
            val days = (0L until 500L).joinToString(",") { """"${today.minusDays(it)}": 60""" }
            serverRule.enqueueJson(200, """{"totalTime": 30000, "days": {$days}}""")
            repository.refreshHistory(serverRule.baseUrl(), "token")
            val history = repository.observeHistory().first()!!
            assertEquals(500, history.daysListened)
            assertEquals(ListeningStats.DAYS_SHOWN, history.secondsByDay.size)
            assertEquals(today.minusDays(ListeningStats.DAYS_SHOWN - 1L), history.secondsByDay.keys.min())
        }

    @Test
    fun `an answer with nothing in it, or days that say nothing, is no listening`() =
        runTest(testDispatcher) {
            val repository = repository()
            serverRule.enqueueJson(
                200,
                """{"totalTime": null, "days": {"null": 60, "2026-12-29": 0, "2026-12-28": null, "2026-13-01": 5}}""",
            )
            serverRule.enqueueJson(200, "{}")
            repeat(2) {
                assertEquals(DomainResult.Success(Unit), repository.refreshHistory(serverRule.baseUrl(), "token"))
                assertEquals(ListeningHistory(0, 0, 0L, emptyMap(), NOW), repository.observeHistory().first())
            }
        }

    @Test
    fun `a read that fails says why, and keeps the copy there was`() =
        runTest(testDispatcher) {
            val repository = repository()
            serverRule.enqueueJson(200, """{"totalTime": 60, "days": {"2026-12-29": 60}}""")
            repository.refreshHistory(serverRule.baseUrl(), "token")
            serverRule.enqueueJson(401, "")
            assertEquals(DomainResult.Failure(CatalogError.AUTH), repository.refreshHistory(serverRule.baseUrl(), "token"))
            serverRule.enqueueJson(500, "")
            assertEquals(DomainResult.Failure(CatalogError.UNKNOWN), repository.refreshHistory(serverRule.baseUrl(), "token"))
            serverRule.enqueueJson(200, """["not what was asked for"]""")
            assertEquals(DomainResult.Failure(CatalogError.UNKNOWN), repository.refreshHistory(serverRule.baseUrl(), "token"))
            assertEquals(DomainResult.Failure(CatalogError.NETWORK), repository.refreshHistory(DEAD_URL, "token"))
            connectivity.setConnected(false)
            assertEquals(
                DomainResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE),
                repository.refreshHistory(serverRule.baseUrl(), "token"),
            )
            assertEquals(4, serverRule.server.requestCount)
            assertEquals(60L, repository.observeHistory().first()?.totalSeconds)
        }

    @Test
    fun `an answer that comes after a sign-out is dropped`() =
        runTest(testDispatcher) {
            val repository = repository()
            owned = false
            serverRule.enqueueJson(200, """{"totalTime": 60, "days": {"2026-12-29": 60}}""")
            repository.refreshHistory(serverRule.baseUrl(), "token")
            assertNull(repository.observeHistory().first())
        }

    @Test
    fun `sessions go out with this device and their book, and count once, in the totals too`() =
        runTest(testDispatcher) {
            val repository = repository()
            database.audiobookDao().upsertAudiobooks(
                listOf(AudiobookEntity("book-1", "lib-1", "Emma", "Jane Austen", "", null, 5_400L)),
            )
            serverRule.enqueueJson(200, """{"totalTime": 600, "days": {"2026-12-28": 600}}""")
            repository.refreshHistory(serverRule.baseUrl(), "token")
            serverRule.takeRequest()
            val today = LocalDate.of(2026, 12, 29)
            val yesterday = today.minusDays(1)
            val listened =
                listOf(
                    session("s-1", "book-1", today, listenedMillis = 89_600L),
                    session("s-2", "gone", yesterday, listenedMillis = 30_000L),
                )
            val store = ListeningSessionStoreImpl(database.listeningSessionDao())
            listened.forEach { store.put(it) }
            // what the server doesn't have yet shows already
            assertEquals(ListeningHistory(0, 2, 720L, mapOf(today to 90L, yesterday to 630L), NOW), repository.observeHistory().first())
            serverRule.enqueueJson(200, """{"results": [{"id": "s-1", "success": true}, {"id": "s-2", "success": false}]}""")
            assertEquals(DomainResult.Success(Unit), repository.sendSessions(serverRule.baseUrl(), "token", listened))
            val request = serverRule.takeRequest()
            assertEquals("POST /api/session/local-all", "${request.method} ${request.path}")
            assertEquals("Bearer token", request.getHeader("Authorization"))
            val body = JsonParser.parseString(request.body.readUtf8()).asJsonObject
            val device = body.getAsJsonObject("deviceInfo")
            assertEquals(listOf("Abstrak", "34"), listOf("clientName", "sdkVersion").map { device[it].asString })
            assertTrue(device["deviceId"].asString.isNotEmpty())
            val expected =
                """
                {"id": "s-1", "libraryId": "lib-1", "libraryItemId": "book-1", "mediaType": "book", "displayTitle": "Emma",
                "displayAuthor": "Jane Austen", "mediaMetadata": {"title": "Emma", "authorName": "Jane Austen"},
                "playMethod": 3, "mediaPlayer": "ExoPlayer", "date": "2026-12-29", "dayOfWeek": "Tuesday",
                "timeListening": 90, "startTime": 0.0, "currentTime": 60.0, "startedAt": 5, "updatedAt": 9}
                """
            assertEquals(JsonParser.parseString(expected), body.getAsJsonArray("sessions")[0])
            // sent or turned down for good, neither is kept; only what the server took still counts
            assertEquals(emptyList<ListeningSession>(), store.getAll())
            assertEquals(ListeningHistory(0, 2, 690L, mapOf(today to 90L, yesterday to 600L), NOW), repository.observeHistory().first())
        }

    @Test
    fun `a session of a book the server has no author for goes out without one, never with the app's own words`() =
        runTest(testDispatcher) {
            val repository = repository()
            database.audiobookDao().upsertAudiobooks(
                listOf(
                    AudiobookEntity("book-1", "lib-1", "Beowulf", "", "", null, 5_400L),
                    AudiobookEntity("book-2", "lib-1", "Edda", "Unknown Author", "", null, 5_400L),
                ),
            )
            serverRule.enqueueJson(200, """{"results": []}""")
            val day = LocalDate.of(2026, 12, 29)
            val listened = listOf("book-1", "book-2").map { session("s-$it", it, day, listenedMillis = 60_000L) }
            repository.sendSessions(serverRule.baseUrl(), "token", listened)
            val body = JsonParser.parseString(serverRule.takeRequest().body.readUtf8()).asJsonObject
            for (sent in body.getAsJsonArray("sessions").map { it.asJsonObject }) {
                assertEquals("", sent["displayAuthor"].asString)
                assertEquals("", sent.getAsJsonObject("mediaMetadata")["authorName"].asString)
            }
        }

    @Test
    fun `sessions that couldn't be sent, or were sent for a sign-in since replaced, stay`() =
        runTest(testDispatcher) {
            val repository = repository()
            val store = ListeningSessionStoreImpl(database.listeningSessionDao())
            store.put(session("s-1", "book-1", LocalDate.of(2026, 12, 29), listenedMillis = 60_000L))
            serverRule.enqueueJson(500, "")
            val failed = repository.sendSessions(serverRule.baseUrl(), "token", store.getAll())
            assertEquals(DomainResult.Failure(CatalogError.UNKNOWN), failed)
            assertEquals(1, store.getAll().size)
            owned = false
            serverRule.enqueueJson(200, """{"results": [{"id": "s-1", "success": true}]}""")
            repository.sendSessions(serverRule.baseUrl(), "token", store.getAll())
            assertEquals(1, store.getAll().size)
        }

    @Test
    fun `this device keeps its name with the server until a sign-out`() =
        runTest(testDispatcher) {
            val store = store()
            val id = store.deviceId()
            store.put(StoredListening(1, 60L, emptyMap(), NOW))
            assertEquals(id, store.deviceId())
            store.clear()
            assertNotEquals(id, store.deviceId())
        }

    @Test
    fun `reads asked for together make one request`() =
        runTest(testDispatcher) {
            val repository = repository()
            serverRule.enqueueJson(200, """{"totalTime": 60, "days": {"2026-12-29": 60}}""")
            val reads = List(3) { async { repository.refreshHistory(serverRule.baseUrl(), "token") } }
            reads.forEach { assertEquals(DomainResult.Success(Unit), it.await()) }
            assertEquals(1, serverRule.server.requestCount)
        }

    private fun TestScope.repository() =
        ListeningStatsRepositoryImpl(
            store = store(),
            bookProgressDao = database.bookProgressDao(),
            sessionDao = database.listeningSessionDao(),
            audiobookDao = database.audiobookDao(),
            device = ListeningDevice(ApplicationProvider.getApplicationContext()),
            serviceFactory = AudiobookshelfLibraryServiceFactory(testManagedClients()),
            connectivityObserver = connectivity,
            sessionOwnership = { owned },
            accountDataLock = AccountDataLock(),
            clock = { NOW },
            ioDispatcher = testDispatcher,
        )

    private fun TestScope.store() =
        ListeningStatsStore(
            PreferenceDataStoreFactory.create(scope = backgroundScope) { files.root.resolve("listening.preferences_pb") },
        )

    private fun session(
        id: String,
        audiobookId: String,
        date: LocalDate,
        listenedMillis: Long,
    ) = ListeningSession(id, "lib-1", audiobookId, date, 5L, 9L, 0.0, 60.0, listenedMillis)

    private fun record(
        audiobookId: String,
        isFinished: Boolean,
    ) = BookProgressEntity(audiobookId, 600.0, 3_600.0, 0.5, isFinished, null, lastUpdateMillis = NOW)

    private companion object {
        const val NOW = 1_700_000_000_000L
    }
}
