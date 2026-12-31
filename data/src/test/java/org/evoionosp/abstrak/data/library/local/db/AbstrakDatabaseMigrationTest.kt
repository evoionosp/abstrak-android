package org.evoionosp.abstrak.data.library.local.db
import android.content.Context
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookEntity
import org.evoionosp.abstrak.data.audiobook.local.entity.BookProgressEntity
import org.evoionosp.abstrak.data.audiobook.local.entity.PendingProgressEntity
import org.evoionosp.abstrak.data.bookmark.local.BookmarkEntity
import org.evoionosp.abstrak.data.bookmark.local.BookmarkSyncState
import org.evoionosp.abstrak.data.download.local.entity.TrackDownloadEntity
import org.evoionosp.abstrak.data.library.local.entity.LibraryEntity
import org.evoionosp.abstrak.data.test.CapturingTree
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import timber.log.Timber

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
            assertEquals(listOf(queuedPlace()), database.bookProgressDao().getAll())
            database.close()
        }

    @Test
    fun `version 2 keeps each book's progress from the shelf's places and the queued saves, the newer of the two`() =
        runTest {
            helper.createDatabase(AbstrakDatabase.NAME, 1).use { db ->
                db.insertVersion1Rows()
                db.insertVersion1Progress()
            }
            helper.runMigrationsAndValidate(AbstrakDatabase.NAME, 2, true, *AbstrakDatabase.MIGRATIONS.toTypedArray()).use { db ->
                assertEquals(
                    listOf(
                        // its queued save is newer than the shelf's place
                        queuedPlace(),
                        // on the shelf only, a book the catalog doesn't have, so of unknown length
                        BookProgressEntity("book-2", 300.0, null, 0.0, false, null, 1_700_000_500_000L),
                        // finished on this device, so off the shelf, with its save still queued
                        BookProgressEntity("book-4", 36_000.0, 36_000.0, 1.0, true, 1_700_000_650_000L, 1_700_000_700_000L),
                        // the shelf's place is newer than its queued save
                        BookProgressEntity("book-5", 500.0, null, 0.0, false, null, 1_700_000_900_000L),
                    ),
                    db.bookProgressRows(),
                )
                assertEquals(0L, db.count("sqlite_master WHERE name = 'continue_listening_items'"))
                assertEquals(3L, db.count("pending_progress"))
                assertEquals(1L, db.count("audiobooks"))
                // when the server last changed or added each book is unknown until the next sync or open reads it
                assertEquals(1L, db.count("audiobooks WHERE updatedAtMillis IS NULL AND addedAtMillis IS NULL"))
                assertEquals(1L, db.count("pragma_table_info('audiobook_details') WHERE name = 'updatedAtMillis'"))
                assertEquals(1L, db.count("bookmarks"))
                assertEquals(1L, db.count("track_downloads"))
            }
        }

    @Test
    fun `version 3 adds the listening the server doesn't have yet, and changes nothing else`() =
        runTest {
            helper.createDatabase(AbstrakDatabase.NAME, 2).use { db ->
                db.insertVersion1Rows()
                db.execSQL(
                    "INSERT INTO book_progress (audiobookId, currentTimeSeconds, durationSeconds, progress, isFinished, " +
                        "finishedAtMillis, lastUpdateMillis, hiddenFromContinueListening) " +
                        "VALUES ('book-1', 1234.5, 75600.0, 0.016, 0, NULL, 1700000000000, 0)",
                )
            }
            helper.runMigrationsAndValidate(AbstrakDatabase.NAME, 3, true, *AbstrakDatabase.MIGRATIONS.toTypedArray()).use { db ->
                assertEquals(0L, db.count("listening_sessions"))
                val place = BookProgressEntity("book-1", 1_234.5, 75_600.0, 0.016, false, null, 1_700_000_000_000L)
                assertEquals(listOf(place), db.bookProgressRows())
                listOf("libraries", "audiobooks", "pending_progress", "bookmarks", "track_downloads").forEach {
                    assertEquals(it, 1L, db.count(it))
                }
            }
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
            val logged = CapturingTree().also(Timber::plant)
            try {
                val downgraded = AbstrakDatabase.build(context)
                assertTrue(downgraded.pendingProgressDao().getAll().isEmpty())
                assertEquals(appVersion, downgraded.openHelper.writableDatabase.version)
                downgraded.close()
                val warning = logged.entries.single()
                assertEquals(Log.WARN, warning.priority)
                assertEquals("The database was written by a newer version of the app: it starts over, empty", warning.message)
            } finally {
                Timber.uproot(logged)
            }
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

    /** Continue Listening's places and more queued saves, as version 1 kept them. */
    private fun SupportSQLiteDatabase.insertVersion1Progress() {
        execSQL(
            "INSERT INTO continue_listening_items (audiobookId, libraryId, progressLastUpdateMillis, currentTimeSeconds) VALUES " +
                "('book-1', 'lib-1', 1699999000000, 1000.0), ('book-2', 'lib-1', 1700000500000, 300.0), " +
                "('book-3', 'lib-1', 1700000600000, NULL), ('book-5', 'lib-1', 1700000900000, 500.0)",
        )
        execSQL(
            "INSERT INTO pending_progress (audiobookId, libraryId, currentTimeSeconds, durationSeconds, isFinished, " +
                "savedAtMillis, finishedAtMillis) VALUES ('book-4', 'lib-1', 36000.0, 36000.0, 1, 1700000700000, 1700000650000), " +
                "('book-5', 'lib-1', 450.0, 36000.0, 0, 1700000800000, NULL)",
        )
    }

    private fun SupportSQLiteDatabase.bookProgressRows(): List<BookProgressEntity> =
        query("SELECT * FROM book_progress ORDER BY audiobookId").use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    fun column(name: String) = cursor.getColumnIndexOrThrow(name)
                    add(
                        BookProgressEntity(
                            audiobookId = cursor.getString(column("audiobookId")),
                            currentTimeSeconds = cursor.getDouble(column("currentTimeSeconds")),
                            durationSeconds = column("durationSeconds").takeUnless(cursor::isNull)?.let(cursor::getDouble),
                            progress = cursor.getDouble(column("progress")),
                            isFinished = cursor.getInt(column("isFinished")) != 0,
                            finishedAtMillis = column("finishedAtMillis").takeUnless(cursor::isNull)?.let(cursor::getLong),
                            lastUpdateMillis = cursor.getLong(column("lastUpdateMillis")),
                            hiddenFromContinueListening = cursor.getInt(column("hiddenFromContinueListening")) != 0,
                        ),
                    )
                }
            }
        }

    private fun SupportSQLiteDatabase.count(from: String): Long =
        query("SELECT COUNT(*) FROM $from").use { cursor ->
            cursor.moveToFirst()
            cursor.getLong(0)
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

    /** Where [queuedProgress] puts the book on the device. */
    private fun queuedPlace() =
        BookProgressEntity(
            audiobookId = "book-1",
            currentTimeSeconds = 1234.5,
            durationSeconds = 75600.0,
            progress = 1234.5 / 75600.0,
            isFinished = false,
            finishedAtMillis = null,
            lastUpdateMillis = 1_700_000_000_000L,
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
