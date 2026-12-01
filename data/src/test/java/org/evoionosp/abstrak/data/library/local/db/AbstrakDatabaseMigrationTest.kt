package org.evoionosp.abstrak.data.library.local.db
import android.content.Context
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookEntity
import org.evoionosp.abstrak.data.audiobook.local.entity.PendingProgressEntity
import org.evoionosp.abstrak.data.bookmark.local.BookmarkEntity
import org.evoionosp.abstrak.data.bookmark.local.BookmarkSyncState
import org.evoionosp.abstrak.data.download.local.entity.TrackDownloadEntity
import org.evoionosp.abstrak.data.library.local.entity.LibraryEntity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AbstrakDatabaseMigrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AbstrakDatabase::class.java)

    @After
    fun tearDown() {
        context.deleteDatabase(AbstrakDatabase.NAME)
    }

    /** A new schema version adds its migration to [AbstrakDatabase.MIGRATIONS] and a `runMigrationsAndValidate` step here. */
    @Test
    fun `an app update keeps the data written at schema version 1`() =
        runTest {
            helper.createDatabase(AbstrakDatabase.NAME, 1).use { it.insertVersion1Rows() }
            val database = AbstrakDatabase.build(context)
            assertEquals(library(), database.libraryDao().getSelectedLibrary())
            assertEquals(listOf(book()), database.audiobookDao().getAudiobooks("lib-1"))
            assertEquals(listOf(queuedProgress()), database.pendingProgressDao().getAll())
            assertEquals(listOf(pendingBookmark()), database.bookmarkDao().getAll())
            assertEquals(listOf(download()), database.trackDownloadDao().getAll())
            database.close()
        }

    @Test
    fun `a schema Room refuses fails the open and keeps the data`() =
        runTest {
            val database = AbstrakDatabase.build(context)
            database.pendingProgressDao().upsert(queuedProgress())
            database.close()
            withFile { execSQL("UPDATE room_master_table SET identity_hash = 'changed in place'") }
            val refused = AbstrakDatabase.build(context)
            assertThrows(IllegalStateException::class.java) { refused.openHelper.writableDatabase }
            refused.close()
            assertEquals(1L, withFile { DatabaseUtils.queryNumEntries(this, "pending_progress") })
        }

    @Test
    fun `a database from a newer app version starts over`() =
        runTest {
            val database = AbstrakDatabase.build(context)
            database.pendingProgressDao().upsert(queuedProgress())
            val appVersion = database.openHelper.writableDatabase.version
            database.close()
            withFile { version = appVersion + 1 }
            val downgraded = AbstrakDatabase.build(context)
            assertTrue(downgraded.pendingProgressDao().getAll().isEmpty())
            assertEquals(appVersion, downgraded.openHelper.writableDatabase.version)
            downgraded.close()
        }

    private fun SupportSQLiteDatabase.insertVersion1Rows() {
        execSQL("INSERT INTO libraries (id, name, displayOrder, isSelected) VALUES ('lib-1', 'Audiobooks', 0, 1)")
        execSQL(
            "INSERT INTO audiobooks (id, libraryId, title, author, coverUrl, series, durationInSeconds, hasAudio) " +
                "VALUES ('book-1', 'lib-1', 'Dune', 'Frank Herbert', 'https://host/cover', 'Dune #1', 75600, 1)",
        )
        execSQL(
            "INSERT INTO pending_progress (audiobookId, libraryId, currentTimeSeconds, durationSeconds, isFinished, " +
                "savedAtMillis, finishedAtMillis) VALUES ('book-1', 'lib-1', 1234.5, 75600.0, 0, 1700000000000, NULL)",
        )
        execSQL(
            "INSERT INTO bookmarks (audiobookId, timeSeconds, title, createdAtMillis, syncState, changedAtMillis) " +
                "VALUES ('book-1', 600.25, 'The litany', 1700000000000, 'PENDING_CREATE', 1700000000001)",
        )
        execSQL(
            "INSERT INTO track_downloads (audiobookId, trackIndex, status, bytesDownloaded, totalBytes, localPath, wifiOnly, " +
                "etag, lastModified, trackIno, updatedAtMillis) " +
                "VALUES ('book-1', 0, 'COMPLETED', 2048, 2048, 'downloads/book-1/0.m4b', 1, 'etag-1', NULL, 'ino-1', 1700000000002)",
        )
    }

    private fun <T> withFile(block: SQLiteDatabase.() -> T): T =
        SQLiteDatabase
            .openDatabase(context.getDatabasePath(AbstrakDatabase.NAME).path, null, SQLiteDatabase.OPEN_READWRITE)
            .use { it.block() }

    private fun library() = LibraryEntity(id = "lib-1", name = "Audiobooks", displayOrder = 0, isSelected = true)

    private fun book() =
        AudiobookEntity(
            id = "book-1",
            libraryId = "lib-1",
            title = "Dune",
            author = "Frank Herbert",
            coverUrl = "https://host/cover",
            series = "Dune #1",
            durationInSeconds = 75600L,
            hasAudio = true,
        )

    private fun queuedProgress() =
        PendingProgressEntity(
            audiobookId = "book-1",
            libraryId = "lib-1",
            currentTimeSeconds = 1234.5,
            durationSeconds = 75600.0,
            isFinished = false,
            savedAtMillis = 1_700_000_000_000L,
        )

    private fun pendingBookmark() =
        BookmarkEntity(
            audiobookId = "book-1",
            timeSeconds = 600.25,
            title = "The litany",
            createdAtMillis = 1_700_000_000_000L,
            syncState = BookmarkSyncState.PENDING_CREATE,
            changedAtMillis = 1_700_000_000_001L,
        )

    private fun download() =
        TrackDownloadEntity(
            audiobookId = "book-1",
            trackIndex = 0,
            status = "COMPLETED",
            bytesDownloaded = 2048L,
            totalBytes = 2048L,
            localPath = "downloads/book-1/0.m4b",
            wifiOnly = true,
            etag = "etag-1",
            trackIno = "ino-1",
            updatedAtMillis = 1_700_000_000_002L,
        )
}
