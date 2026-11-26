package org.evoionosp.abstrak.data.bookmark.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface BookmarkDao {
    @Query(
        "SELECT * FROM bookmarks WHERE audiobookId = :audiobookId AND syncState != 'PENDING_DELETE' ORDER BY timeSeconds",
    )
    fun observeVisible(audiobookId: String): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks WHERE audiobookId = :audiobookId AND timeSeconds = :timeSeconds")
    suspend fun get(
        audiobookId: String,
        timeSeconds: Double,
    ): BookmarkEntity?

    @Query("SELECT * FROM bookmarks")
    suspend fun getAll(): List<BookmarkEntity>

    @Query("SELECT * FROM bookmarks WHERE syncState != 'SYNCED' ORDER BY changedAtMillis")
    suspend fun getPending(): List<BookmarkEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM bookmarks WHERE syncState != 'SYNCED')")
    suspend fun hasPending(): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: BookmarkEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<BookmarkEntity>)

    @Delete
    suspend fun deleteAll(entities: List<BookmarkEntity>)

    /** Marks a change the server took as done, unless the bookmark changed again since it was sent. */
    @Query(
        """
        UPDATE bookmarks SET syncState = 'SYNCED'
        WHERE audiobookId = :audiobookId AND timeSeconds = :timeSeconds
            AND syncState = :sentState AND changedAtMillis = :sentChangedAtMillis
        """,
    )
    suspend fun markSyncedIfUnchanged(
        audiobookId: String,
        timeSeconds: Double,
        sentState: String,
        sentChangedAtMillis: Long,
    ): Int

    /** Drops a bookmark once its change is settled, unless it changed again since it was sent. */
    @Query(
        """
        DELETE FROM bookmarks
        WHERE audiobookId = :audiobookId AND timeSeconds = :timeSeconds
            AND syncState = :sentState AND changedAtMillis = :sentChangedAtMillis
        """,
    )
    suspend fun deleteIfUnchanged(
        audiobookId: String,
        timeSeconds: Double,
        sentState: String,
        sentChangedAtMillis: Long,
    ): Int
}
