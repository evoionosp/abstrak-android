package org.evoionosp.abstrak.data.library.local.db
import android.util.Log
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory

/**
 * Room's open helper, starting the database over when Room refuses the file as not fitting the
 * app's schema (see [isRoomSchemaMismatch]): the pre-release policy is a reset on a known schema
 * change, never on an unexpected error, which fails the open and keeps the file.
 */
class ResettingOpenHelperFactory(
    private val delegate: SupportSQLiteOpenHelper.Factory = FrameworkSQLiteOpenHelperFactory(),
) : SupportSQLiteOpenHelper.Factory {
    override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper =
        delegate.create(
            SupportSQLiteOpenHelper.Configuration(
                context = configuration.context,
                name = configuration.name,
                callback = ResettingCallback(configuration.callback),
                useNoBackupDirectory = configuration.useNoBackupDirectory,
                allowDataLossOnRecovery = configuration.allowDataLossOnRecovery,
            ),
        )
}

internal class ResettingCallback(
    private val room: SupportSQLiteOpenHelper.Callback,
) : SupportSQLiteOpenHelper.Callback(room.version) {
    override fun onConfigure(db: SupportSQLiteDatabase) = room.onConfigure(db)

    override fun onCreate(db: SupportSQLiteDatabase) = startOverIfFailing(db) { room.onCreate(db) }

    override fun onUpgrade(
        db: SupportSQLiteDatabase,
        oldVersion: Int,
        newVersion: Int,
    ) = startOverIfFailing(db) { room.onUpgrade(db, oldVersion, newVersion) }

    override fun onDowngrade(
        db: SupportSQLiteDatabase,
        oldVersion: Int,
        newVersion: Int,
    ) = startOverIfFailing(db) { room.onDowngrade(db, oldVersion, newVersion) }

    override fun onOpen(db: SupportSQLiteDatabase) {
        try {
            room.onOpen(db)
        } catch (failure: Exception) {
            if (!failure.isRoomSchemaMismatch()) throw failure
            Log.w(TAG, "The database doesn't fit the app's schema; starting it over", failure)
            db.execSQL("PRAGMA foreign_keys = OFF")
            db.beginTransaction()
            try {
                db.dropEverything()
                room.onCreate(db)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            room.onOpen(db)
        }
    }

    override fun onCorruption(db: SupportSQLiteDatabase) = room.onCorruption(db)

    private inline fun startOverIfFailing(
        db: SupportSQLiteDatabase,
        step: () -> Unit,
    ) {
        try {
            step()
        } catch (failure: Exception) {
            if (!failure.isRoomSchemaMismatch()) throw failure
            Log.w(TAG, "Room refused the database's schema; starting it over", failure)
            db.dropEverything()
            room.onCreate(db)
        }
    }

    private companion object {
        const val TAG = "AbstrakDatabase"
    }
}

/**
 * Whether Room refused the file for not fitting the app's schema: changed in place at the same
 * version (its identity check), a file it can't validate, or a migration that's missing or leaves
 * the schema wrong. Room says each with an [IllegalStateException] and one of these messages (the
 * Room version is pinned, and a test opens real files against plain Room to keep them honest).
 * Anything else, a full or failing disk, a locked or read-only file, a bug in a callback, isn't
 * one: starting over would throw away unsent progress and bookmarks for something that may pass.
 */
internal fun Throwable.isRoomSchemaMismatch(): Boolean {
    if (this !is IllegalStateException) return false
    val text = message.orEmpty()
    return ROOM_SCHEMA_REFUSALS.any { text.startsWith(it) } ||
        (text.startsWith("A migration from ") && "was required but not found" in text)
}

private val ROOM_SCHEMA_REFUSALS =
    listOf(
        "Room cannot verify the data integrity",
        "Pre-packaged database has an invalid schema",
        "Migration didn't properly handle",
    )

internal fun SupportSQLiteDatabase.dropEverything() {
    val objects =
        buildList {
            query("SELECT type, name FROM sqlite_master WHERE type IN ('table', 'view')").use { cursor ->
                while (cursor.moveToNext()) {
                    val name = cursor.getString(1)
                    if (!name.startsWith("sqlite_") && name != "android_metadata") add(cursor.getString(0) to name)
                }
            }
        }
    objects.sortedByDescending { (type, _) -> type == "view" }.forEach { (type, name) ->
        execSQL("DROP ${if (type == "view") "VIEW" else "TABLE"} IF EXISTS `$name`")
    }
}
