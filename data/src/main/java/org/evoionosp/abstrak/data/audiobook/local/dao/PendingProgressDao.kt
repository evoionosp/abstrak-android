package org.evoionosp.abstrak.data.audiobook.local.dao
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import org.evoionosp.abstrak.data.audiobook.local.entity.PendingProgressEntity

@Dao
interface PendingProgressDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: PendingProgressEntity)

    /**
     * Queues a save unless a newer one is already queued for the book, in one statement: a save that
     * arrives late, read before the queued one (a delayed playback save after Reset), must not
     * replace it.
     */
    @Query(
        """
        INSERT OR REPLACE INTO pending_progress
            (audiobookId, libraryId, currentTimeSeconds, durationSeconds, isFinished, savedAtMillis, finishedAtMillis)
        SELECT :audiobookId, :libraryId, :currentTimeSeconds, :durationSeconds, :isFinished, :savedAtMillis, :finishedAtMillis
        WHERE NOT EXISTS (
            SELECT 1 FROM pending_progress WHERE audiobookId = :audiobookId AND savedAtMillis > :savedAtMillis
        )
        """,
    )
    suspend fun upsertUnlessNewerQueued(
        audiobookId: String,
        libraryId: String,
        currentTimeSeconds: Double,
        durationSeconds: Double?,
        isFinished: Boolean,
        savedAtMillis: Long,
        finishedAtMillis: Long?,
    )

    @Query("SELECT * FROM pending_progress WHERE audiobookId = :audiobookId")
    suspend fun get(audiobookId: String): PendingProgressEntity?

    @Query("SELECT * FROM pending_progress ORDER BY savedAtMillis")
    suspend fun getAll(): List<PendingProgressEntity>

    @Query("SELECT * FROM pending_progress WHERE libraryId = :libraryId")
    suspend fun getForLibrary(libraryId: String): List<PendingProgressEntity>

    @Query(
        """
        DELETE FROM pending_progress
        WHERE audiobookId = :audiobookId
            AND savedAtMillis = :savedAtMillis
            AND currentTimeSeconds = :currentTimeSeconds
            AND isFinished = :isFinished
        """,
    )
    suspend fun deleteIfUnchanged(
        audiobookId: String,
        savedAtMillis: Long,
        currentTimeSeconds: Double,
        isFinished: Boolean,
    ): Int
}
