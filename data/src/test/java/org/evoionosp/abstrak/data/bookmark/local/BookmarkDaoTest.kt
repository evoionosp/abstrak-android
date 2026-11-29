package org.evoionosp.abstrak.data.bookmark.local

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.data.library.local.db.AbstrakDatabase
import org.evoionosp.abstrak.data.test.TestDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * BookmarkDao's queries name sync states as text, the way Room stores the enum; these run them
 * against a real database, so a renamed state or a mistyped query fails here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BookmarkDaoTest {
    private lateinit var database: AbstrakDatabase
    private lateinit var dao: BookmarkDao

    @Before
    fun setUp() {
        database = TestDatabase.create()
        dao = database.bookmarkDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `a book shows its bookmarks in order, leaving out ones waiting to be deleted`() =
        runTest {
            dao.upsertAll(
                listOf(
                    row(time = 90.0, state = BookmarkSyncState.PENDING_RENAME),
                    row(time = 30.0, state = BookmarkSyncState.SYNCED),
                    row(time = 60.0, state = BookmarkSyncState.PENDING_DELETE),
                    row(time = 10.0, state = BookmarkSyncState.PENDING_CREATE),
                    row(time = 5.0, state = BookmarkSyncState.SYNCED, audiobookId = "other"),
                ),
            )
            assertEquals(listOf(10.0, 30.0, 90.0), dao.observeVisible("book").first().map { it.timeSeconds })
        }

    @Test
    fun `every change not yet sent is pending, oldest first, and synced ones aren't`() =
        runTest {
            assertFalse(dao.hasPending())
            dao.upsertAll(
                listOf(
                    row(time = 1.0, state = BookmarkSyncState.SYNCED, changedAt = 1L),
                    row(time = 2.0, state = BookmarkSyncState.PENDING_DELETE, changedAt = 4L),
                    row(time = 3.0, state = BookmarkSyncState.PENDING_CREATE, changedAt = 2L),
                    row(time = 4.0, state = BookmarkSyncState.PENDING_RENAME, changedAt = 3L),
                ),
            )
            assertTrue(dao.hasPending())
            assertEquals(listOf(3.0, 4.0, 2.0), dao.getPending().map { it.timeSeconds })
        }

    @Test
    fun `a sent change settles only while the bookmark is as it was sent`() =
        runTest {
            dao.upsert(row(time = 1.0, state = BookmarkSyncState.PENDING_CREATE, changedAt = 5L))
            // changed again since it was sent: stays pending
            assertEquals(0, dao.markSyncedIfUnchanged("book", 1.0, BookmarkSyncState.PENDING_CREATE.name, 4L))
            assertEquals(BookmarkSyncState.PENDING_CREATE, dao.get("book", 1.0)?.syncState)
            assertEquals(1, dao.markSyncedIfUnchanged("book", 1.0, BookmarkSyncState.PENDING_CREATE.name, 5L))
            assertEquals(BookmarkSyncState.SYNCED, dao.get("book", 1.0)?.syncState)
            assertFalse(dao.hasPending())

            dao.upsert(row(time = 2.0, state = BookmarkSyncState.PENDING_DELETE, changedAt = 7L))
            assertEquals(0, dao.deleteIfUnchanged("book", 2.0, BookmarkSyncState.PENDING_RENAME.name, 7L))
            assertEquals(1, dao.deleteIfUnchanged("book", 2.0, BookmarkSyncState.PENDING_DELETE.name, 7L))
            assertNull(dao.get("book", 2.0))
        }

    private fun row(
        time: Double,
        state: BookmarkSyncState,
        audiobookId: String = "book",
        changedAt: Long = 1L,
    ) = BookmarkEntity(
        audiobookId = audiobookId,
        timeSeconds = time,
        title = "At $time",
        createdAtMillis = 1L,
        syncState = state,
        changedAtMillis = changedAt,
    )
}
