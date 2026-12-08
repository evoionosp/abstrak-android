package org.evoionosp.abstrak.data.bookmark

import android.util.Log
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.evoionosp.abstrak.data.bookmark.local.BookmarkEntity
import org.evoionosp.abstrak.data.bookmark.local.BookmarkSyncState
import org.evoionosp.abstrak.data.bookmark.repository.BookmarkRepositoryImpl
import org.evoionosp.abstrak.data.library.local.db.AbstrakDatabase
import org.evoionosp.abstrak.data.library.remote.api.AudiobookshelfLibraryServiceFactory
import org.evoionosp.abstrak.data.test.CapturingTree
import org.evoionosp.abstrak.data.test.FakeConnectivityObserver
import org.evoionosp.abstrak.data.test.MockWebServerRule
import org.evoionosp.abstrak.data.test.TestDatabase
import org.evoionosp.abstrak.data.test.testManagedClients
import org.evoionosp.abstrak.domain.bookmark.model.Bookmark
import org.evoionosp.abstrak.domain.bookmark.repository.BookmarkSyncResult
import org.evoionosp.abstrak.domain.session.SessionOwnership
import org.evoionosp.abstrak.domain.time.WallClock
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import timber.log.Timber

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BookmarkRepositoryImplTest {
    @get:Rule
    val serverRule = MockWebServerRule()
    private val testDispatcher = StandardTestDispatcher()
    private val connectivity = FakeConnectivityObserver()
    private var now = 1_000L
    private lateinit var database: AbstrakDatabase
    private lateinit var repository: BookmarkRepositoryImpl

    private val bookmark = Bookmark("book", 252.0, "Chapter 1 · 4:12", createdAtMillis = 900L)

    @Before
    fun setUp() {
        database = TestDatabase.create()
        repository =
            BookmarkRepositoryImpl(
                database = database,
                bookmarkDao = database.bookmarkDao(),
                serviceFactory = AudiobookshelfLibraryServiceFactory(testManagedClients()),
                connectivityObserver = connectivity,
                clock = WallClock { now++ },
                ioDispatcher = testDispatcher,
                sessionOwnership = SessionOwnership { true },
            )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun sync(pull: Boolean = false) = repository.sync(serverRule.baseUrl(), "token", pull)

    private fun row(time: Double = 252.0): BookmarkEntity? = kotlinx.coroutines.runBlocking { database.bookmarkDao().get("book", time) }

    private fun RecordedRequest.json() = JSONObject(body.readUtf8())

    @Test
    fun `a new bookmark shows at once and waits to be sent`() =
        runTest(testDispatcher) {
            assertTrue(repository.addBookmark(bookmark))
            assertEquals(listOf(bookmark), repository.observeBookmarks("book").first())
            assertEquals(BookmarkSyncState.PENDING_CREATE, row()?.syncState)
            assertTrue(repository.hasPendingChanges())
        }

    @Test
    fun `adding where the second already has a bookmark adds nothing`() =
        runTest(testDispatcher) {
            repository.addBookmark(bookmark)
            assertFalse(repository.addBookmark(bookmark.copy(title = "Other")))
            assertEquals("Chapter 1 · 4:12", repository.getBookmark("book", 252.0)?.title)
        }

    @Test
    fun `sending a new bookmark posts its second and title, then it counts as synced`() =
        runTest(testDispatcher) {
            repository.addBookmark(bookmark)
            serverRule.enqueueJson(200, """{"libraryItemId":"book","time":252,"title":"Chapter 1 · 4:12","createdAt":5}""")
            assertEquals(BookmarkSyncResult.DONE, sync())
            val request = serverRule.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("/api/me/item/book/bookmark", request.path)
            assertEquals("Bearer token", request.getHeader("Authorization"))
            val body = request.json()
            assertEquals(252.0, body.getDouble("time"), 0.0)
            assertEquals("Chapter 1 · 4:12", body.getString("title"))
            assertEquals(BookmarkSyncState.SYNCED, row()?.syncState)
            assertFalse(repository.hasPendingChanges())
        }

    @Test
    fun `a sync that had something to send leaves a breadcrumb of what it sent and what is still queued`() =
        runTest(testDispatcher) {
            val logged = CapturingTree().also(Timber::plant)
            try {
                repository.addBookmark(bookmark)
                repository.addBookmark(bookmark.copy(timeSeconds = 600.0, title = "The litany"))
                serverRule.enqueueJson(200, """{"libraryItemId":"book","time":252,"title":"Chapter 1 · 4:12"}""")
                serverRule.enqueueJson(500, "{}")
                assertEquals(BookmarkSyncResult.RETRY, sync())
                val breadcrumb = logged.entries.single { it.priority == Log.INFO }
                assertEquals("Bookmark sync RETRY: 1 sent or settled, 1 still queued", breadcrumb.message)
            } finally {
                Timber.uproot(logged)
            }
        }

    @Test
    fun `a sync with nothing to send leaves no breadcrumb`() =
        runTest(testDispatcher) {
            val logged = CapturingTree().also(Timber::plant)
            try {
                assertEquals(BookmarkSyncResult.DONE, sync())
                assertTrue(logged.entries.none { it.priority == Log.INFO })
            } finally {
                Timber.uproot(logged)
            }
        }

    @Test
    fun `a bookmark changed while its send is out stays queued and goes out again with the change`() =
        runTest(testDispatcher) {
            repository.addBookmark(bookmark)
            val titles = mutableListOf<String>()
            serverRule.server.dispatcher =
                object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse {
                        val title = request.json().getString("title")
                        titles += title
                        if (titles.size == 1) {
                            kotlinx.coroutines.runBlocking {
                                val sent = database.bookmarkDao().get("book", 252.0)!!
                                database.bookmarkDao().upsert(
                                    sent.copy(
                                        title = "Renamed mid-flight",
                                        changedAtMillis =
                                            sent.changedAtMillis + 1,
                                    ),
                                )
                            }
                        }
                        return MockResponse().setResponseCode(200).setBody("""{"libraryItemId":"book","time":252,"title":"$title"}""")
                    }
                }
            assertEquals(BookmarkSyncResult.DONE, sync())
            assertEquals(listOf("Chapter 1 · 4:12", "Renamed mid-flight"), titles)
            assertEquals(BookmarkSyncState.SYNCED, row()?.syncState)
            assertEquals("Renamed mid-flight", row()?.title)
        }

    @Test
    fun `renaming a synced bookmark patches its title, and renaming one not yet sent just changes what gets created`() =
        runTest(testDispatcher) {
            database.bookmarkDao().upsert(BookmarkEntity("book", 10.0, "Old", 1L, BookmarkSyncState.SYNCED, 1L))
            repository.renameBookmark("book", 10.0, "The duel")
            assertEquals(BookmarkSyncState.PENDING_RENAME, row(10.0)?.syncState)
            repository.addBookmark(bookmark)
            repository.renameBookmark("book", 252.0, "Renamed early")
            assertEquals(BookmarkSyncState.PENDING_CREATE, row()?.syncState)
            serverRule.enqueueJson(200, """{"libraryItemId":"book","time":10,"title":"The duel"}""")
            serverRule.enqueueJson(200, """{"libraryItemId":"book","time":252,"title":"Renamed early"}""")
            assertEquals(BookmarkSyncResult.DONE, sync())
            val rename = serverRule.takeRequest()
            assertEquals("PATCH" to "/api/me/item/book/bookmark", rename.method to rename.path)
            assertEquals("The duel", rename.json().getString("title"))
            val create = serverRule.takeRequest()
            assertEquals("POST", create.method)
            assertEquals("Renamed early", create.json().getString("title"))
        }

    @Test
    fun `deleting hides the bookmark at once, then deletes it on the server by its exact second`() =
        runTest(testDispatcher) {
            database.bookmarkDao().upsert(BookmarkEntity("book", 12.5, "Half", 1L, BookmarkSyncState.SYNCED, 1L))
            repository.deleteBookmark("book", 12.5)
            assertEquals(emptyList<Bookmark>(), repository.observeBookmarks("book").first())
            assertNull(repository.getBookmark("book", 12.5))
            serverRule.enqueuePlainText(200, "OK")
            assertEquals(BookmarkSyncResult.DONE, sync())
            val request = serverRule.takeRequest()
            assertEquals("DELETE" to "/api/me/item/book/bookmark/12.5", request.method to request.path)
            assertNull(row(12.5))
        }

    @Test
    fun `a delete the server finds nothing for, or a rename of a bookmark deleted elsewhere, settles`() =
        runTest(testDispatcher) {
            database.bookmarkDao().upsert(BookmarkEntity("book", 1.0, "Gone", 1L, BookmarkSyncState.PENDING_DELETE, 1L))
            database.bookmarkDao().upsert(BookmarkEntity("book", 2.0, "Renamed", 1L, BookmarkSyncState.PENDING_RENAME, 2L))
            serverRule.enqueuePlainText(404, "Not Found")
            serverRule.enqueuePlainText(404, "Not Found")
            assertEquals(BookmarkSyncResult.DONE, sync())
            assertNull(row(1.0))
            assertNull(row(2.0))
        }

    @Test
    fun `undoing a delete brings the bookmark back and sends it again`() =
        runTest(testDispatcher) {
            database.bookmarkDao().upsert(BookmarkEntity("book", 252.0, "Mine", 900L, BookmarkSyncState.SYNCED, 1L))
            repository.deleteBookmark("book", 252.0)
            repository.restoreBookmark(Bookmark("book", 252.0, "Mine", 900L))
            assertEquals(listOf(Bookmark("book", 252.0, "Mine", 900L)), repository.observeBookmarks("book").first())
            assertEquals(BookmarkSyncState.PENDING_CREATE, row()?.syncState)
        }

    @Test
    fun `offline, nothing is sent and the changes stay queued`() =
        runTest(testDispatcher) {
            connectivity.setConnected(false)
            repository.addBookmark(bookmark)
            assertEquals(BookmarkSyncResult.RETRY, sync(pull = true))
            assertEquals(0, serverRule.server.requestCount)
            assertTrue(repository.hasPendingChanges())
        }

    @Test
    fun `a server error leaves the change queued, and a turned-down session ends the run signed out`() =
        runTest(testDispatcher) {
            repository.addBookmark(bookmark)
            serverRule.enqueueJson(500, "{}")
            assertEquals(BookmarkSyncResult.RETRY, sync())
            assertEquals(BookmarkSyncState.PENDING_CREATE, row()?.syncState)
            serverRule.enqueueJson(401, "{}")
            assertEquals(BookmarkSyncResult.SIGNED_OUT, sync())
            assertEquals(BookmarkSyncState.PENDING_CREATE, row()?.syncState)
        }

    @Test
    fun `reading from the server brings in bookmarks made elsewhere and drops ones deleted elsewhere`() =
        runTest(testDispatcher) {
            database.bookmarkDao().upsert(BookmarkEntity("book", 5.0, "Deleted on the web", 1L, BookmarkSyncState.SYNCED, 1L))
            serverRule.enqueueJson(
                200,
                """
                {"id":"user","username":"demo","mediaProgress":[],
                 "bookmarks":[{"libraryItemId":"book","time":42,"title":"From the web","createdAt":7},
                              {"libraryItemId":"other","time":1.5,"title":"Another book","createdAt":8}]}
                """.trimIndent(),
            )
            assertEquals(BookmarkSyncResult.DONE, sync(pull = true))
            val request = serverRule.takeRequest()
            assertEquals("GET" to "/api/me", request.method to request.path)
            assertEquals(listOf(Bookmark("book", 42.0, "From the web", 7L)), repository.observeBookmarks("book").first())
            assertEquals(listOf(Bookmark("other", 1.5, "Another book", 8L)), repository.observeBookmarks("other").first())
        }

    @Test
    fun `changes aren't sent with a session that no longer speaks for the signed-in account`() =
        runTest(testDispatcher) {
            val replaced =
                BookmarkRepositoryImpl(
                    database = database,
                    bookmarkDao = database.bookmarkDao(),
                    serviceFactory = AudiobookshelfLibraryServiceFactory(testManagedClients()),
                    connectivityObserver = connectivity,
                    clock = WallClock { now++ },
                    ioDispatcher = testDispatcher,
                    sessionOwnership = SessionOwnership { false },
                )
            replaced.addBookmark(bookmark)
            assertEquals(BookmarkSyncResult.SIGNED_OUT, replaced.sync(serverRule.baseUrl(), "token", pull = false))
            assertEquals(0, serverRule.server.requestCount)
            assertEquals(BookmarkSyncState.PENDING_CREATE, row()?.syncState)
        }

    @Test
    fun `bookmarks read after the session ended stay out of the database`() =
        runTest(testDispatcher) {
            val signedOut =
                BookmarkRepositoryImpl(
                    database = database,
                    bookmarkDao = database.bookmarkDao(),
                    serviceFactory = AudiobookshelfLibraryServiceFactory(testManagedClients()),
                    connectivityObserver = connectivity,
                    clock = WallClock { now++ },
                    ioDispatcher = testDispatcher,
                    sessionOwnership = SessionOwnership { false },
                )
            serverRule.enqueueJson(200, """{"bookmarks":[{"libraryItemId":"book","time":42,"title":"Theirs","createdAt":9}]}""")
            assertEquals(BookmarkSyncResult.SIGNED_OUT, signedOut.sync(serverRule.baseUrl(), "token", pull = true))
            assertNull(row(42.0))
        }

    @Test
    fun `changes go out before the read, so the read reflects them`() =
        runTest(testDispatcher) {
            repository.addBookmark(bookmark)
            serverRule.enqueueJson(200, """{"libraryItemId":"book","time":252,"title":"Chapter 1 · 4:12"}""")
            serverRule.enqueueJson(200, """{"bookmarks":[{"libraryItemId":"book","time":252,"title":"Chapter 1 · 4:12","createdAt":9}]}""")
            assertEquals(BookmarkSyncResult.DONE, sync(pull = true))
            assertEquals("POST", serverRule.takeRequest().method)
            assertEquals("GET", serverRule.takeRequest().method)
            assertEquals(BookmarkSyncState.SYNCED, row()?.syncState)
            assertEquals(9L, row()?.createdAtMillis)
        }

    @Test
    fun `a read is skipped when a change could not go out`() =
        runTest(testDispatcher) {
            repository.addBookmark(bookmark)
            serverRule.enqueueJson(503, "{}")
            assertEquals(BookmarkSyncResult.RETRY, sync(pull = true))
            assertEquals(1, serverRule.server.requestCount)
        }
}
