package org.evoionosp.abstrak.data.library.local.db
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import timber.log.Timber

/** Says so when the database starts over: only one a newer app version wrote does, after a developer's downgrade. */
internal object DatabaseResetLog : RoomDatabase.Callback() {
    override fun onDestructiveMigration(db: SupportSQLiteDatabase) {
        Timber.w("The database was written by a newer version of the app: it starts over, empty")
    }
}
