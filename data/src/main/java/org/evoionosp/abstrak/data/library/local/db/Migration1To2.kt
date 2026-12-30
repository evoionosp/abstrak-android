package org.evoionosp.abstrak.data.library.local.db
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Version 2 keeps every book's progress on the device (`book_progress`), in place of the selected library's Continue
 * Listening shelf. The shelf's known places and the queued saves move over, the newer of the two per book, so an
 * offline update still shows where the user is. It also keeps when the server last changed each book, as the library's
 * sync and the book's details brought it (`updatedAtMillis`), and when it was added to the library (`addedAtMillis`),
 * both unknown for what version 1 kept until it's read again.
 */
internal object Migration1To2 : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `audiobooks` ADD COLUMN `updatedAtMillis` INTEGER")
        db.execSQL("ALTER TABLE `audiobook_details` ADD COLUMN `updatedAtMillis` INTEGER")
        db.execSQL("ALTER TABLE `audiobooks` ADD COLUMN `addedAtMillis` INTEGER")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `book_progress` (`audiobookId` TEXT NOT NULL, " +
                "`currentTimeSeconds` REAL NOT NULL, `durationSeconds` REAL, `progress` REAL NOT NULL, " +
                "`isFinished` INTEGER NOT NULL, `finishedAtMillis` INTEGER, `lastUpdateMillis` INTEGER NOT NULL, " +
                "`hiddenFromContinueListening` INTEGER NOT NULL, PRIMARY KEY(`audiobookId`))",
        )
        db.execSQL(
            "INSERT OR REPLACE INTO book_progress (audiobookId, currentTimeSeconds, durationSeconds, progress, " +
                "isFinished, finishedAtMillis, lastUpdateMillis, hiddenFromContinueListening) " +
                "SELECT shelf.audiobookId, MAX(shelf.currentTimeSeconds, 0.0), " +
                "CASE WHEN book.durationInSeconds > 0 THEN book.durationInSeconds END, " +
                "CASE WHEN book.durationInSeconds > 0 " +
                "THEN MIN(MAX(shelf.currentTimeSeconds * 1.0 / book.durationInSeconds, 0.0), 1.0) ELSE 0.0 END, " +
                "0, NULL, shelf.progressLastUpdateMillis, 0 " +
                "FROM continue_listening_items AS shelf " +
                "LEFT JOIN audiobooks AS book ON book.id = shelf.audiobookId " +
                "WHERE shelf.currentTimeSeconds IS NOT NULL",
        )
        db.execSQL(
            "INSERT OR REPLACE INTO book_progress (audiobookId, currentTimeSeconds, durationSeconds, progress, " +
                "isFinished, finishedAtMillis, lastUpdateMillis, hiddenFromContinueListening) " +
                "SELECT queued.audiobookId, MAX(queued.currentTimeSeconds, 0.0), " +
                "CASE WHEN queued.durationSeconds > 0 THEN queued.durationSeconds END, " +
                "CASE WHEN queued.isFinished THEN 1.0 WHEN queued.durationSeconds > 0 " +
                "THEN MIN(MAX(queued.currentTimeSeconds / queued.durationSeconds, 0.0), 1.0) ELSE 0.0 END, " +
                "queued.isFinished, CASE WHEN queued.isFinished THEN queued.finishedAtMillis END, " +
                "queued.savedAtMillis, 0 " +
                "FROM pending_progress AS queued " +
                "WHERE NOT EXISTS (SELECT 1 FROM book_progress AS kept " +
                "WHERE kept.audiobookId = queued.audiobookId AND kept.lastUpdateMillis >= queued.savedAtMillis)",
        )
        db.execSQL("DROP TABLE IF EXISTS `continue_listening_items`")
    }
}
