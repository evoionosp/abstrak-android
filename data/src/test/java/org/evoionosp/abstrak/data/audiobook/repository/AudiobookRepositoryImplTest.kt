package org.evoionosp.abstrak.data.audiobook.repository
import app.cash.turbine.test
import io.mockk.every
import io.mockk.mockk
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookEntity
import org.evoionosp.abstrak.data.audiobook.local.entity.BookProgressEntity
import org.evoionosp.abstrak.data.library.local.db.AbstrakDatabase
import org.evoionosp.abstrak.data.library.local.entity.LibrarySyncStateEntity
import org.evoionosp.abstrak.data.library.remote.api.AudiobookshelfLibraryServiceFactory
import org.evoionosp.abstrak.data.test.DEAD_URL
import org.evoionosp.abstrak.data.test.FakeConnectivityObserver
import org.evoionosp.abstrak.data.test.MockWebServerRule
import org.evoionosp.abstrak.data.test.TestDatabase
import org.evoionosp.abstrak.data.test.testManagedClients
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.library.model.SyncStatus
import org.evoionosp.abstrak.domain.server.ServerReachability
import org.evoionosp.abstrak.domain.session.SessionOwnership
import org.evoionosp.abstrak.domain.time.WallClock
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
class AudiobookRepositoryImplTest {
    @get:Rule
    val serverRule = MockWebServerRule()
    private val testDispatcher = StandardTestDispatcher()
    private val connectivity = FakeConnectivityObserver()
    private lateinit var database: AbstrakDatabase
    private lateinit var repository: AudiobookRepositoryImpl

    @Before
    fun setUp() {
        database = TestDatabase.create()
        repository =
            AudiobookRepositoryImpl(
                database = database,
                audiobookDao = database.audiobookDao(),
                audiobookDetailDao = database.audiobookDetailDao(),
                bookProgressDao = database.bookProgressDao(),
                pendingProgressDao = database.pendingProgressDao(),
                syncStateDao = database.librarySyncStateDao(),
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
    fun `refreshAudiobooks offline fails and marks sync failed without cache`() =
        runTest(testDispatcher) {
            connectivity.setConnected(false)
            val result =
                repository.refreshAudiobooks(
                    baseUrl = serverRule.baseUrl(),
                    accessToken = "token",
                    libraryId = "lib1",
                )
            assertEquals(DomainResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE), result)
            val sync = database.librarySyncStateDao().getSyncState("lib1")!!
            assertEquals("FAILED", sync.status)
            assertEquals("CONNECTIVITY_UNAVAILABLE", sync.error)
        }

    @Test
    fun `refreshAudiobooks offline marks sync stale when cache exists`() =
        runTest(testDispatcher) {
            connectivity.setConnected(false)
            database.audiobookDao().upsertAudiobooks(listOf(cachedBook()))
            val result =
                repository.refreshAudiobooks(
                    baseUrl = serverRule.baseUrl(),
                    accessToken = "token",
                    libraryId = "lib1",
                )
            assertEquals(DomainResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE), result)
            val sync = database.librarySyncStateDao().getSyncState("lib1")!!
            assertEquals("STALE", sync.status)
        }

    @Test
    fun `refreshAudiobooks success replaces library items and marks sync success`() =
        runTest(testDispatcher) {
            serverRule.enqueueJson(
                200,
                """{"results": [${bookJson(id = "item1")}, ${bookJson(id = "item2")}]}""",
            )
            val result =
                repository.refreshAudiobooks(
                    baseUrl = serverRule.baseUrl(),
                    accessToken = "token",
                    libraryId = "lib1",
                )
            assertEquals(DomainResult.Success(Unit), result)
            val cached = database.audiobookDao().getAudiobooks("lib1")
            assertEquals(listOf("item1", "item2"), cached.map { it.id })
            assertEquals("Frank Herbert", cached.first().author)
            val sync = database.librarySyncStateDao().getSyncState("lib1")!!
            assertEquals("SUCCESS", sync.status)
            assertNotNull(sync.lastSyncedAtMillis)
        }

    @Test
    fun `a late library answer cannot replace a newer library's items`() =
        runTest(testDispatcher) { overlappingLibrarySyncs(olderStatus = 200, newerStatus = 200, expectedBook = "new") }

    @Test
    fun `a late library failure cannot mark a newer successful sync stale`() =
        runTest(testDispatcher) { overlappingLibrarySyncs(olderStatus = 500, newerStatus = 200, expectedBook = "new") }

    @Test
    fun `a newer sync failure does not discard the background sync's successful snapshot`() =
        runTest(testDispatcher) { overlappingLibrarySyncs(olderStatus = 200, newerStatus = 500, expectedBook = "old") }

    private suspend fun TestScope.overlappingLibrarySyncs(
        olderStatus: Int,
        newerStatus: Int,
        expectedBook: String,
    ) {
        val firstRequest = CompletableDeferred<Unit>()
        val releaseFirst = CountDownLatch(1)
        serverRule.server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    if (request.getHeader("Authorization") == "Bearer old") {
                        firstRequest.complete(Unit)
                        check(releaseFirst.await(10, TimeUnit.SECONDS))
                        return MockResponse().setResponseCode(olderStatus).setBody("""{"results": [${bookJson(id = "old")}]}""")
                    }
                    return MockResponse().setResponseCode(newerStatus).setBody("""{"results": [${bookJson(id = "new")}]}""")
                }
            }
        val older = async { repository.refreshAudiobooks(serverRule.baseUrl(), "old", "lib1") }
        try {
            firstRequest.await()
            val expected = if (newerStatus == 200) DomainResult.Success(Unit) else DomainResult.Failure(CatalogError.UNKNOWN)
            assertEquals(expected, repository.refreshAudiobooks(serverRule.baseUrl(), "new", "lib1"))
        } finally {
            releaseFirst.countDown()
        }
        older.await()
        assertEquals(listOf(expectedBook), database.audiobookDao().getAudiobooks("lib1").map { it.id })
        assertEquals("SUCCESS", database.librarySyncStateDao().getSyncState("lib1")?.status)
    }

    /** The server sends its authors joined twice, "First Last" and then "Last, First"; the first is the one to keep. */
    @Test
    fun `refreshAudiobooks keeps co-authors as the server joins them`() =
        runTest(testDispatcher) {
            serverRule.enqueueJson(
                200,
                """{"results": [{"id": "item1", "libraryId": "lib1", "mediaType": "book",
                    "media": {"duration": 100.0, "metadata": {"title": "Good Omens",
                      "authorName": "Terry Pratchett, Neil Gaiman", "authorNameLF": "Pratchett, Terry, Gaiman, Neil"}}}]}""",
            )
            repository.refreshAudiobooks(baseUrl = serverRule.baseUrl(), accessToken = "token", libraryId = "lib1")
            assertEquals(
                "Terry Pratchett, Neil Gaiman",
                database
                    .audiobookDao()
                    .getAudiobooks("lib1")
                    .single()
                    .author,
            )
        }

    @Test
    fun `refreshAudiobookDetail keeps co-authors as the server joins them`() =
        runTest(testDispatcher) {
            serverRule.enqueueJson(
                200,
                """{"id": "item1", "libraryId": "lib1", "mediaType": "book",
                    "media": {"duration": 100.0, "metadata": {"title": "Good Omens",
                      "authors": [{"id": "a1", "name": "Terry Pratchett"}, {"id": "a2", "name": "Neil Gaiman"}],
                      "authorName": "Terry Pratchett, Neil Gaiman", "authorNameLF": "Pratchett, Terry, Gaiman, Neil"}}}""",
            )
            repository.refreshAudiobookDetail(
                baseUrl = serverRule.baseUrl(),
                accessToken = "token",
                libraryId = "lib1",
                audiobookId = "item1",
            )
            repository.observeAudiobookDetail("lib1", "item1").filterNotNull().test {
                assertEquals("Terry Pratchett, Neil Gaiman", awaitItem().audiobook.author)
            }
        }

    @Test
    fun `refreshAudiobooks propagates auth errors without cache fallback`() =
        runTest(testDispatcher) {
            serverRule.enqueueJson(401, "{}")
            val result =
                repository.refreshAudiobooks(
                    baseUrl = serverRule.baseUrl(),
                    accessToken = "stale-token",
                    libraryId = "lib1",
                )
            assertEquals(DomainResult.Failure(CatalogError.AUTH), result)
        }

    @Test
    fun `refreshAudiobookDetail caches detail chapters and tracks`() =
        runTest(testDispatcher) {
            serverRule.enqueueJson(200, fullBookJson())
            val result =
                repository.refreshAudiobookDetail(
                    baseUrl = serverRule.baseUrl(),
                    accessToken = "token",
                    libraryId = "lib1",
                    audiobookId = "item1",
                )
            assertEquals(DomainResult.Success(Unit), result)
            repository.observeAudiobookDetail("lib1", "item1").filterNotNull().test {
                val detail = awaitItem()
                assertEquals("Dune", detail.audiobook.title)
                assertEquals("Desert epic.", detail.description)
                assertEquals(listOf("One", "Two"), detail.chapters.map { it.title })
                assertEquals(listOf(0, 1), detail.tracks.map { it.index })
                assertTrue(
                    detail.tracks
                        .single { it.index == 0 }
                        .remoteUrl
                        .endsWith("/audio/1.mp3"),
                )
            }
        }

    @Test
    fun `the library's sync and a book's details keep when the server last changed the book`() =
        runTest(testDispatcher) {
            serverRule.enqueueJson(
                200,
                """{"results": [{"id": "item1", "libraryId": "lib1", "mediaType": "book", "updatedAt": 1700000000000,
                    "media": {"duration": 200.0, "metadata": {"title": "Dune", "authorName": "Frank Herbert"}}}]}""",
            )
            repository.refreshAudiobooks(baseUrl = serverRule.baseUrl(), accessToken = "token", libraryId = "lib1")
            assertEquals(1_700_000_000_000L, repository.observeAudiobook("lib1", "item1").first()?.updatedAtMillis)
            serverRule.enqueueJson(200, fullBookJson(updatedAt = 1_700_000_500_000L))
            repository.refreshAudiobookDetail(serverRule.baseUrl(), "token", "lib1", "item1")
            assertEquals(1_700_000_500_000L, repository.observeAudiobookDetail("lib1", "item1").first()?.updatedAtMillis)
            assertEquals(1_700_000_500_000L, repository.observeAudiobook("lib1", "item1").first()?.updatedAtMillis)
        }

    @Test
    fun `a book's detail asked for again while it's on its way is read once`() =
        runTest(testDispatcher) {
            serverRule.enqueueJson(200, fullBookJson())
            val reads = List(2) { async { repository.refreshAudiobookDetail(serverRule.baseUrl(), "token", "lib1", "item1") } }
            reads.forEach { assertEquals(DomainResult.Success(Unit), it.await()) }
            assertEquals(1, serverRule.server.requestCount)
        }

    @Test
    fun `a book's detail answered after the session ended isn't written`() =
        runTest(testDispatcher) {
            val signedOut =
                AudiobookRepositoryImpl(
                    database = database,
                    audiobookDao = database.audiobookDao(),
                    audiobookDetailDao = database.audiobookDetailDao(),
                    bookProgressDao = database.bookProgressDao(),
                    pendingProgressDao = database.pendingProgressDao(),
                    syncStateDao = database.librarySyncStateDao(),
                    serviceFactory = AudiobookshelfLibraryServiceFactory(testManagedClients()),
                    connectivityObserver = connectivity,
                    ioDispatcher = testDispatcher,
                    sessionOwnership = SessionOwnership { false },
                    clock = WallClock { 0L },
                    serverReachability = ServerReachability { false },
                )
            serverRule.enqueueJson(200, fullBookJson())
            signedOut.refreshAudiobookDetail(serverRule.baseUrl(), "token", "lib1", "item1")
            assertNull(signedOut.observeAudiobookDetail("lib1", "item1").first())
        }

    @Test
    fun `a library refresh begun before the session ended leaves no sync state behind`() =
        runTest(testDispatcher) {
            val signedOut =
                AudiobookRepositoryImpl(
                    database = database,
                    audiobookDao = database.audiobookDao(),
                    audiobookDetailDao = database.audiobookDetailDao(),
                    bookProgressDao = database.bookProgressDao(),
                    pendingProgressDao = database.pendingProgressDao(),
                    syncStateDao = database.librarySyncStateDao(),
                    serviceFactory = AudiobookshelfLibraryServiceFactory(testManagedClients()),
                    connectivityObserver = connectivity,
                    ioDispatcher = testDispatcher,
                    sessionOwnership = SessionOwnership { false },
                    clock = WallClock { 0L },
                    serverReachability = ServerReachability { false },
                )
            serverRule.enqueueJson(500, "{}")
            signedOut.refreshAudiobooks(serverRule.baseUrl(), "token", "lib1")
            connectivity.setConnected(false)
            signedOut.refreshAudiobooks(serverRule.baseUrl(), "token", "lib1")
            assertNull(database.librarySyncStateDao().getSyncState("lib1"))
        }

    @Test
    fun `refreshAudiobookDetail maps not found and rejects non-books`() =
        runTest(testDispatcher) {
            serverRule.enqueueJson(404, "{}")
            assertEquals(
                DomainResult.Failure(CatalogError.NOT_FOUND),
                repository.refreshAudiobookDetail(
                    baseUrl = serverRule.baseUrl(),
                    accessToken = "token",
                    libraryId = "lib1",
                    audiobookId = "missing",
                ),
            )
            serverRule.enqueueJson(200, bookJson(id = "pod1", mediaType = "podcast"))
            assertEquals(
                DomainResult.Failure(CatalogError.NOT_FOUND),
                repository.refreshAudiobookDetail(
                    baseUrl = serverRule.baseUrl(),
                    accessToken = "token",
                    libraryId = "lib1",
                    audiobookId = "pod1",
                ),
            )
        }

    @Test
    fun `refreshAudiobooks keeps ebooks apart from audiobooks`() =
        runTest(testDispatcher) {
            serverRule.enqueueJson(
                200,
                """{"results": [
                    ${minifiedJson(id = "audio", numTracks = 2, duration = 600.0)},
                    ${minifiedJson(id = "ebook", numTracks = 0, duration = 0.0)}
                ]}""",
            )
            repository.refreshAudiobooks(baseUrl = serverRule.baseUrl(), accessToken = "token", libraryId = "lib1")
            repository.observeAudiobooks("lib1").test {
                val books = awaitItem().associateBy { it.id }
                assertTrue(books.getValue("audio").hasAudio)
                assertFalse(books.getValue("ebook").hasAudio)
            }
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
    fun `the library's sync keeps when each book was added`() =
        runTest(testDispatcher) {
            serverRule.enqueueJson(
                200,
                """{"results": [{"id": "item1", "libraryId": "lib1", "mediaType": "book", "addedAt": 1600000000000,
                    "media": {"duration": 200.0, "metadata": {"title": "Dune", "authorName": "Frank Herbert"}}}]}""",
            )
            repository.refreshAudiobooks(baseUrl = serverRule.baseUrl(), accessToken = "token", libraryId = "lib1")
            assertEquals(1_600_000_000_000L, repository.observeAudiobook("lib1", "item1").first()?.addedAtMillis)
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
    fun `observeAudiobooks emits cached books`() =
        runTest(testDispatcher) {
            database.audiobookDao().upsertAudiobooks(listOf(cachedBook()))
            repository.observeAudiobooks("lib1").test {
                assertEquals(listOf("cached"), awaitItem().map { it.id })
            }
        }

    @Test
    fun `observeAllAudiobooks emits every library's books by title`() =
        runTest(testDispatcher) {
            database.audiobookDao().upsertAudiobooks(
                listOf(
                    cachedBook().copy(id = "dune", libraryId = "lib1", title = "dune"),
                    cachedBook().copy(id = "children", libraryId = "lib2", title = "Children of Dune"),
                ),
            )
            repository.observeAllAudiobooks().test {
                val books = awaitItem()
                assertEquals(listOf("children", "dune"), books.map { it.id })
                assertEquals(listOf("lib2", "lib1"), books.map { it.libraryId })
            }
        }

    @Test
    fun `observeAudiobook emits the requested book or null`() =
        runTest(testDispatcher) {
            database.audiobookDao().upsertAudiobooks(listOf(cachedBook()))
            repository.observeAudiobook("lib1", "cached").filterNotNull().test {
                assertEquals("Cached", awaitItem().title)
            }
            repository.observeAudiobook("lib1", "missing").test {
                assertEquals(null, awaitItem())
            }
        }

    @Test
    fun `observeLibrarySyncStatus maps stored state`() =
        runTest(testDispatcher) {
            repository.observeLibrarySyncStatus("lib1").test {
                assertEquals(SyncStatus.Idle, awaitItem())
            }
            database.librarySyncStateDao().upsert(
                LibrarySyncStateEntity("lib1", "SUCCESS", 1L, null),
            )
            repository.observeLibrarySyncStatus("lib1").test {
                assertEquals(SyncStatus.Success(1L), awaitItem())
            }
        }

    @Test
    fun `refreshAudiobookDetail maps transport failures`() =
        runTest(testDispatcher) {
            connectivity.setConnected(false)
            assertEquals(
                DomainResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE),
                repository.refreshAudiobookDetail(
                    baseUrl = serverRule.baseUrl(),
                    accessToken = "token",
                    libraryId = "lib1",
                    audiobookId = "item1",
                ),
            )
            connectivity.setConnected(true)
            serverRule.enqueueJson(200, bookJson(id = ""))
            assertEquals(
                DomainResult.Failure(CatalogError.NOT_FOUND),
                repository.refreshAudiobookDetail(
                    baseUrl = serverRule.baseUrl(),
                    accessToken = "token",
                    libraryId = "lib1",
                    audiobookId = "item1",
                ),
            )
            assertEquals(
                DomainResult.Failure(CatalogError.UNKNOWN),
                repository.refreshAudiobookDetail(
                    baseUrl = "",
                    accessToken = "token",
                    libraryId = "lib1",
                    audiobookId = "item1",
                ),
            )
            val deadUrl = DEAD_URL
            serverRule.server.shutdown()
            assertEquals(
                DomainResult.Failure(CatalogError.NETWORK),
                repository.refreshAudiobookDetail(
                    baseUrl = deadUrl,
                    accessToken = "token",
                    libraryId = "lib1",
                    audiobookId = "item1",
                ),
            )
        }

    @Test
    fun `refreshAudiobookDetail maps http errors`() =
        runTest(testDispatcher) {
            serverRule.enqueueJson(401, "{}")
            assertEquals(
                DomainResult.Failure(CatalogError.AUTH),
                repository.refreshAudiobookDetail(
                    baseUrl = serverRule.baseUrl(),
                    accessToken = "stale",
                    libraryId = "lib1",
                    audiobookId = "item1",
                ),
            )
            serverRule.enqueueJson(500, "{}")
            assertEquals(
                DomainResult.Failure(CatalogError.UNKNOWN),
                repository.refreshAudiobookDetail(
                    baseUrl = serverRule.baseUrl(),
                    accessToken = "token",
                    libraryId = "lib1",
                    audiobookId = "item1",
                ),
            )
        }

    @Test
    fun `refreshAudiobooks maps unexpected errors and marks sync failed`() =
        runTest(testDispatcher) {
            serverRule.enqueueJson(500, "{}")
            assertEquals(
                DomainResult.Failure(CatalogError.UNKNOWN),
                repository.refreshAudiobooks(
                    baseUrl = serverRule.baseUrl(),
                    accessToken = "token",
                    libraryId = "lib1",
                ),
            )
            val failed = database.librarySyncStateDao().getSyncState("lib1")!!
            assertEquals("FAILED", failed.status)
            assertEquals("UNKNOWN", failed.error)
            assertEquals(
                DomainResult.Failure(CatalogError.UNKNOWN),
                repository.refreshAudiobooks(
                    baseUrl = "",
                    accessToken = "token",
                    libraryId = "lib1",
                ),
            )
            val deadUrl = DEAD_URL
            serverRule.server.shutdown()
            assertEquals(
                DomainResult.Failure(CatalogError.NETWORK),
                repository.refreshAudiobooks(
                    baseUrl = deadUrl,
                    accessToken = "token",
                    libraryId = "lib1",
                ),
            )
        }

    @Test
    fun `refreshAudiobooks marks sync stale on unexpected failures with cache`() =
        runTest(testDispatcher) {
            database.audiobookDao().upsertAudiobooks(listOf(cachedBook()))
            val failingFactory = mockk<AudiobookshelfLibraryServiceFactory>()
            every { failingFactory.create(any()) } throws IllegalStateException("boom")
            val failingRepository =
                AudiobookRepositoryImpl(
                    database = database,
                    audiobookDao = database.audiobookDao(),
                    audiobookDetailDao = database.audiobookDetailDao(),
                    bookProgressDao = database.bookProgressDao(),
                    pendingProgressDao = database.pendingProgressDao(),
                    syncStateDao = database.librarySyncStateDao(),
                    serviceFactory = failingFactory,
                    connectivityObserver = connectivity,
                    ioDispatcher = testDispatcher,
                    sessionOwnership = SessionOwnership { true },
                    clock = WallClock { 0L },
                    serverReachability = ServerReachability { false },
                )
            assertEquals(
                DomainResult.Failure(CatalogError.UNKNOWN),
                failingRepository.refreshAudiobooks(
                    baseUrl = serverRule.baseUrl(),
                    accessToken = "token",
                    libraryId = "lib1",
                ),
            )
            val stale = database.librarySyncStateDao().getSyncState("lib1")!!
            assertEquals("STALE", stale.status)
            assertEquals("UNKNOWN", stale.error)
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
            fun repositoryThrowing(code: Int): AudiobookRepositoryImpl {
                val failingFactory = mockk<AudiobookshelfLibraryServiceFactory>()
                every { failingFactory.create(any()) } throws
                    HttpException(
                        Response.error<String>(code, "".toResponseBody("text/plain".toMediaType())),
                    )
                return AudiobookRepositoryImpl(
                    database = database,
                    audiobookDao = database.audiobookDao(),
                    audiobookDetailDao = database.audiobookDetailDao(),
                    bookProgressDao = database.bookProgressDao(),
                    pendingProgressDao = database.pendingProgressDao(),
                    syncStateDao = database.librarySyncStateDao(),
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

    private fun cachedBook(): AudiobookEntity =
        AudiobookEntity(
            id = "cached",
            libraryId = "lib1",
            title = "Cached",
            author = "Author",
            coverUrl = "https://host/cover",
            series = null,
            durationInSeconds = 10L,
        )

    private fun bookJson(
        id: String,
        libraryId: String = "lib1",
        mediaType: String = "book",
    ): String =
        """{"id": "$id", "libraryId": "$libraryId", "mediaType": "$mediaType",
            "media": {"duration": 7265.0,
              "metadata": {"title": "Dune", "authorName": "Frank Herbert", "authorNameLF": "Herbert, Frank"}}}"""

    private fun minifiedJson(
        id: String,
        numTracks: Int,
        duration: Double,
    ): String =
        """{"id": "$id", "libraryId": "lib1", "mediaType": "book",
            "media": {"duration": $duration, "numTracks": $numTracks,
              "metadata": {"title": "Title $id", "authorName": "Author"}}}"""

    private fun fullBookJson(updatedAt: Long? = null): String =
        """{"id": "item1", "libraryId": "lib1", "mediaType": "book",${updatedAt?.let { " \"updatedAt\": $it," }.orEmpty()}
            "media": {"duration": 200.0,
              "metadata": {"title": "Dune", "authorName": "Frank Herbert", "authorNameLF": "Herbert, Frank",
                "description": "Desert epic."},
              "chapters": [
                {"title": "One", "start": 0.0, "end": 100.0},
                {"title": "Two", "start": 100.0, "end": 200.0}
              ],
              "tracks": [
                {"index": 0, "startOffset": 0.0, "duration": 100.0,
                 "title": "Part 1", "contentUrl": "/audio/1.mp3", "mimeType": "audio/mpeg"},
                {"index": 1, "startOffset": 100.0, "duration": 100.0,
                 "title": "Part 2", "contentUrl": "/audio/2.mp3", "mimeType": "audio/mpeg"}
              ]}}"""
}
