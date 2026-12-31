package org.evoionosp.abstrak.data.audiobook.repository

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.evoionosp.abstrak.data.audiobook.local.entity.BookProgressEntity
import org.evoionosp.abstrak.data.library.local.db.AbstrakDatabase
import org.evoionosp.abstrak.data.library.remote.api.AudiobookshelfLibraryServiceFactory
import org.evoionosp.abstrak.data.test.DEAD_URL
import org.evoionosp.abstrak.data.test.FakeConnectivityObserver
import org.evoionosp.abstrak.data.test.MockWebServerRule
import org.evoionosp.abstrak.data.test.TestDatabase
import org.evoionosp.abstrak.data.test.testManagedClients
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.server.ServerReachability
import org.evoionosp.abstrak.domain.session.SessionOwnership
import org.evoionosp.abstrak.domain.time.WallClock
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.HttpException
import retrofit2.Response

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ProgressRepositoryImplTest {
    @get:Rule
    val serverRule = MockWebServerRule()
    private val testDispatcher = StandardTestDispatcher()
    private val connectivity = FakeConnectivityObserver()
    private lateinit var database: AbstrakDatabase
    private lateinit var repository: ProgressRepositoryImpl

    @Before
    fun setUp() {
        database = TestDatabase.create()
        repository =
            ProgressRepositoryImpl(
                database = database,
                bookProgressDao = database.bookProgressDao(),
                pendingProgressDao = database.pendingProgressDao(),
                serviceFactory = AudiobookshelfLibraryServiceFactory(testManagedClients()),
                connectivityObserver = connectivity,
                ioDispatcher = testDispatcher,
                sessionOwnership = SessionOwnership { true },
                clock = WallClock { 0L },
                serverReachability = ServerReachability { false },
            )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `fetchProgress maps server progress`() =
        runTest(testDispatcher) {
            serverRule.enqueueJson(
                200,
                """{"currentTime": 120.5, "duration": 600.0, "isFinished": false, "lastUpdate": 1700000000000}""",
            )
            val result =
                repository.fetchProgress(
                    baseUrl = serverRule.baseUrl(),
                    accessToken = "token",
                    audiobookId = "item1",
                )
            assertEquals(
                DomainResult.Success(PlaybackProgress(120.5, 600.0, false, lastUpdateMillis = 1_700_000_000_000L)),
                result,
            )
        }

    @Test
    fun `the books started are those the device's records say were started or finished`() =
        runTest(testDispatcher) {
            database.bookProgressDao().upsertAll(
                listOf(
                    BookProgressEntity("started", 60.0, 600.0, 0.1, false, null, 1L),
                    BookProgressEntity("finished", 0.0, 600.0, 1.0, true, 2L, 2L),
                    BookProgressEntity("reset", 0.0, 600.0, 0.0, false, null, 3L),
                ),
            )
            assertEquals(setOf("started", "finished"), repository.observeStartedBooks().first())
        }

    @Test
    fun `the book's own record, the same as the device's, leaves the device's as it is, off Continue Listening too`() =
        runTest(testDispatcher) {
            val kept =
                BookProgressEntity(
                    audiobookId = "item1",
                    currentTimeSeconds = 120.5,
                    durationSeconds = 600.0,
                    progress = 0.2,
                    isFinished = false,
                    finishedAtMillis = null,
                    lastUpdateMillis = 1_700_000_000_000L,
                    hiddenFromContinueListening = true,
                )
            database.bookProgressDao().upsert(kept)
            serverRule.enqueueJson(
                200,
                """{"libraryItemId": "item1", "currentTime": 120.5, "duration": 600.0, "progress": 0.2,
                    "isFinished": false, "lastUpdate": 1700000000000, "hideFromContinueListening": true}""",
            )
            repository.fetchProgress(baseUrl = serverRule.baseUrl(), accessToken = "token", audiobookId = "item1")
            assertEquals(kept, database.bookProgressDao().get("item1"))
        }

    @Test
    fun `fetchProgress returns null progress on 404 and auth on 401`() =
        runTest(testDispatcher) {
            serverRule.enqueueJson(404, "{}")
            assertEquals(
                DomainResult.Success(null),
                repository.fetchProgress(
                    baseUrl = serverRule.baseUrl(),
                    accessToken = "token",
                    audiobookId = "item1",
                ),
            )
            serverRule.enqueueJson(401, "{}")
            assertEquals(
                DomainResult.Failure(CatalogError.AUTH),
                repository.fetchProgress(
                    baseUrl = serverRule.baseUrl(),
                    accessToken = "stale",
                    audiobookId = "item1",
                ),
            )
        }

    @Test
    fun `a 403 turns progress down for good instead of reading as a session to sign in again`() =
        runTest(testDispatcher) {
            serverRule.enqueueJson(403, "{}")
            assertEquals(
                DomainResult.Success(null),
                repository.fetchProgress(baseUrl = serverRule.baseUrl(), accessToken = "token", audiobookId = "item1"),
            )
            serverRule.enqueueJson(403, "{}")
            assertEquals(
                DomainResult.Failure(CatalogError.NOT_FOUND),
                repository.saveProgress(
                    baseUrl = serverRule.baseUrl(),
                    accessToken = "token",
                    audiobookId = "item1",
                    progress = PlaybackProgress(1.0, 2.0, false),
                ),
            )
        }

    @Test
    fun `saveProgress sends when the position was recorded as lastUpdate`() =
        runTest(testDispatcher) {
            serverRule.enqueueJson(200, "{}")
            serverRule.enqueueJson(200, "{}")
            repository.saveProgress(
                baseUrl = serverRule.baseUrl(),
                accessToken = "token",
                audiobookId = "item1",
                progress = PlaybackProgress(150.0, 300.0, false, lastUpdateMillis = 1_700_000_000_000L),
            )
            assertEquals(1_700_000_000_000L, JSONObject(serverRule.takeRequest().body.readUtf8()).getLong("lastUpdate"))
            repository.saveProgress(
                baseUrl = serverRule.baseUrl(),
                accessToken = "token",
                audiobookId = "item1",
                progress = PlaybackProgress(150.0, 300.0, false),
            )
            assertFalse(JSONObject(serverRule.takeRequest().body.readUtf8()).has("lastUpdate"))
        }

    @Test
    fun `progress keeps when the book was finished, and a finishing save sends it`() =
        runTest(testDispatcher) {
            serverRule.enqueueJson(
                200,
                """{"currentTime": 600.0, "duration": 600.0, "isFinished": true, "lastUpdate": 1700000000500, "finishedAt": 1700000000000}""",
            )
            val fetched =
                repository.fetchProgress(baseUrl = serverRule.baseUrl(), accessToken = "token", audiobookId = "item1")
            assertEquals(1_700_000_000_000L, (fetched as DomainResult.Success).data?.finishedAtMillis)
            serverRule.takeRequest()
            serverRule.enqueueJson(200, "{}")
            serverRule.enqueueJson(200, "{}")
            serverRule.enqueueJson(200, "{}")
            repository.saveProgress(
                baseUrl = serverRule.baseUrl(),
                accessToken = "token",
                audiobookId = "item1",
                progress = PlaybackProgress(600.0, 600.0, true, lastUpdateMillis = 1_800_000_000_000L),
            )
            assertEquals(1_800_000_000_000L, JSONObject(serverRule.takeRequest().body.readUtf8()).getLong("finishedAt"))
            repository.saveProgress(
                baseUrl = serverRule.baseUrl(),
                accessToken = "token",
                audiobookId = "item1",
                progress =
                    PlaybackProgress(
                        600.0,
                        600.0,
                        true,
                        lastUpdateMillis = 1_800_000_000_000L,
                        finishedAtMillis = 1_700_000_000_000L,
                    ),
            )
            assertEquals(1_700_000_000_000L, JSONObject(serverRule.takeRequest().body.readUtf8()).getLong("finishedAt"))
            repository.saveProgress(
                baseUrl = serverRule.baseUrl(),
                accessToken = "token",
                audiobookId = "item1",
                progress = PlaybackProgress(300.0, 600.0, false, lastUpdateMillis = 1_800_000_000_000L),
            )
            assertFalse(JSONObject(serverRule.takeRequest().body.readUtf8()).has("finishedAt"))
        }

    @Test
    fun `saveProgress posts derived ratio and honors offline`() =
        runTest(testDispatcher) {
            serverRule.enqueueJson(200, "{}")
            val result =
                repository.saveProgress(
                    baseUrl = serverRule.baseUrl(),
                    accessToken = "token",
                    audiobookId = "item1",
                    progress = PlaybackProgress(150.0, 300.0, false),
                )
            assertEquals(DomainResult.Success(Unit), result)
            val body = JSONObject(serverRule.takeRequest().body.readUtf8())
            assertEquals(150.0, body.getDouble("currentTime"), 0.0)
            assertEquals(300.0, body.getDouble("duration"), 0.0)
            assertEquals(0.5, body.getDouble("progress"), 0.0)
            assertEquals(false, body.getBoolean("isFinished"))
            connectivity.setConnected(false)
            assertEquals(
                DomainResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE),
                repository.saveProgress(
                    baseUrl = serverRule.baseUrl(),
                    accessToken = "token",
                    audiobookId = "item1",
                    progress = PlaybackProgress(1.0, 2.0, false),
                ),
            )
        }

    @Test
    fun `fetchProgress maps transport failures`() =
        runTest(testDispatcher) {
            connectivity.setConnected(false)
            assertEquals(
                DomainResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE),
                repository.fetchProgress(
                    baseUrl = serverRule.baseUrl(),
                    accessToken = "token",
                    audiobookId = "item1",
                ),
            )
            connectivity.setConnected(true)
            assertEquals(
                DomainResult.Failure(CatalogError.UNKNOWN),
                repository.fetchProgress(
                    baseUrl = "",
                    accessToken = "token",
                    audiobookId = "item1",
                ),
            )
            val deadUrl = DEAD_URL
            serverRule.server.shutdown()
            assertEquals(
                DomainResult.Failure(CatalogError.NETWORK),
                repository.fetchProgress(
                    baseUrl = deadUrl,
                    accessToken = "token",
                    audiobookId = "item1",
                ),
            )
        }

    @Test
    fun `saveProgress maps failures and zero duration`() =
        runTest(testDispatcher) {
            serverRule.enqueueJson(200, "{}")
            assertEquals(
                DomainResult.Success(Unit),
                repository.saveProgress(
                    baseUrl = serverRule.baseUrl(),
                    accessToken = "token",
                    audiobookId = "item1",
                    progress = PlaybackProgress(10.0, 0.0, false),
                ),
            )
            val zeroDurationBody = JSONObject(serverRule.takeRequest().body.readUtf8())
            assertEquals(0.0, zeroDurationBody.getDouble("progress"), 0.0)
            serverRule.enqueueJson(401, "{}")
            assertEquals(
                DomainResult.Failure(CatalogError.AUTH),
                repository.saveProgress(
                    baseUrl = serverRule.baseUrl(),
                    accessToken = "stale",
                    audiobookId = "item1",
                    progress = PlaybackProgress(1.0, 2.0, false),
                ),
            )
            serverRule.enqueueJson(404, "{}")
            assertEquals(
                DomainResult.Failure(CatalogError.NOT_FOUND),
                repository.saveProgress(
                    baseUrl = serverRule.baseUrl(),
                    accessToken = "token",
                    audiobookId = "item1",
                    progress = PlaybackProgress(1.0, 2.0, false),
                ),
            )
            serverRule.enqueueJson(500, "{}")
            assertEquals(
                DomainResult.Failure(CatalogError.UNKNOWN),
                repository.saveProgress(
                    baseUrl = serverRule.baseUrl(),
                    accessToken = "token",
                    audiobookId = "item1",
                    progress = PlaybackProgress(1.0, 2.0, false),
                ),
            )
            assertEquals(
                DomainResult.Failure(CatalogError.UNKNOWN),
                repository.saveProgress(
                    baseUrl = "",
                    accessToken = "token",
                    audiobookId = "item1",
                    progress = PlaybackProgress(1.0, 2.0, false),
                ),
            )
            val deadUrl = DEAD_URL
            serverRule.server.shutdown()
            assertEquals(
                DomainResult.Failure(CatalogError.NETWORK),
                repository.saveProgress(
                    baseUrl = deadUrl,
                    accessToken = "token",
                    audiobookId = "item1",
                    progress = PlaybackProgress(1.0, 2.0, false),
                ),
            )
        }

    @Test
    fun `saveProgress maps http failures from the service`() =
        runTest(testDispatcher) {
            fun repositoryThrowing(code: Int): ProgressRepositoryImpl {
                val failingFactory = mockk<AudiobookshelfLibraryServiceFactory>()
                every { failingFactory.create(any()) } throws
                    HttpException(
                        Response.error<String>(code, "".toResponseBody("text/plain".toMediaType())),
                    )
                return ProgressRepositoryImpl(
                    database = database,
                    bookProgressDao = database.bookProgressDao(),
                    pendingProgressDao = database.pendingProgressDao(),
                    serviceFactory = failingFactory,
                    connectivityObserver = connectivity,
                    ioDispatcher = testDispatcher,
                    sessionOwnership = SessionOwnership { true },
                    clock = WallClock { 0L },
                    serverReachability = ServerReachability { false },
                )
            }

            suspend fun saveProgressWith(code: Int): DomainResult<Unit> =
                repositoryThrowing(code).saveProgress(
                    baseUrl = serverRule.baseUrl(),
                    accessToken = "token",
                    audiobookId = "item1",
                    progress = PlaybackProgress(1.0, 2.0, false),
                )
            assertEquals(DomainResult.Failure(CatalogError.AUTH), saveProgressWith(401))
            assertEquals(DomainResult.Failure(CatalogError.NOT_FOUND), saveProgressWith(404))
            assertEquals(DomainResult.Failure(CatalogError.UNKNOWN), saveProgressWith(500))
        }
}
