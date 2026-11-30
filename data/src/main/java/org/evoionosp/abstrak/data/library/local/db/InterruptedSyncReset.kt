package org.evoionosp.abstrak.data.library.local.db
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

/** Settles syncs still marked as syncing when the database opens: the previous process cut them short. */
internal object InterruptedSyncReset : RoomDatabase.Callback() {
    internal const val SQL =
        "UPDATE library_sync_state SET error = 'UNKNOWN', status = CASE " +
            "WHEN EXISTS (SELECT 1 FROM audiobooks WHERE audiobooks.libraryId = library_sync_state.libraryId) " +
            "THEN 'STALE' ELSE 'FAILED' END " +
            "WHERE status = 'SYNCING'"

    override fun onOpen(db: SupportSQLiteDatabase) {
        db.execSQL(SQL)
    }
}
