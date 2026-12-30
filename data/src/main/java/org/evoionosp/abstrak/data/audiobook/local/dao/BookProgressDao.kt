package org.evoionosp.abstrak.data.audiobook.local.dao
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookEntity
import org.evoionosp.abstrak.data.audiobook.local.entity.BookProgressEntity

data class ShelfBook(
    @Embedded val audiobook: AudiobookEntity,
    @ColumnInfo(name = "currentTimeSeconds") val currentTimeSeconds: Double,
)

/** Where a book in progress is. */
data class ProgressPlace(
    val audiobookId: String,
    val currentTimeSeconds: Double,
)

@Dao
interface BookProgressDao {
    @Query("SELECT * FROM book_progress WHERE audiobookId = :audiobookId")
    fun observe(audiobookId: String): Flow<BookProgressEntity?>

    @Query("SELECT * FROM book_progress WHERE audiobookId = :audiobookId")
    suspend fun get(audiobookId: String): BookProgressEntity?

    @Query("SELECT * FROM book_progress")
    suspend fun getAll(): List<BookProgressEntity>

    /** Every book started or finished. */
    @Query("SELECT audiobookId FROM book_progress WHERE isFinished = 1 OR currentTimeSeconds > 0")
    fun observeStarted(): Flow<List<String>>

    @Query("SELECT audiobookId FROM book_progress WHERE isFinished = 1")
    fun observeFinished(): Flow<List<String>>

    /** Every book in progress, started and not finished, with its place. */
    @Query("SELECT audiobookId, currentTimeSeconds FROM book_progress WHERE isFinished = 0 AND currentTimeSeconds > 0")
    fun observePlaces(): Flow<List<ProgressPlace>>

    /** [libraryId]'s books in progress, the latest listened to first: its Continue Listening shelf. */
    @Query(
        """
        SELECT audiobooks.*, book_progress.currentTimeSeconds
        FROM book_progress
        INNER JOIN audiobooks ON audiobooks.id = book_progress.audiobookId
        WHERE audiobooks.libraryId = :libraryId
            AND audiobooks.hasAudio = 1
            AND book_progress.isFinished = 0
            AND book_progress.hiddenFromContinueListening = 0
            AND book_progress.currentTimeSeconds > 0
        ORDER BY book_progress.lastUpdateMillis DESC
        LIMIT :limit
        """,
    )
    fun observeContinueListening(
        libraryId: String,
        limit: Int,
    ): Flow<List<ShelfBook>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: BookProgressEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<BookProgressEntity>)

    @Query("DELETE FROM book_progress WHERE audiobookId = :audiobookId")
    suspend fun delete(audiobookId: String)

    /** Keep [audiobookIds] to a few hundred: older Android versions bind at most 999 values a statement. */
    @Query("DELETE FROM book_progress WHERE audiobookId IN (:audiobookIds)")
    suspend fun deleteAll(audiobookIds: List<String>)
}
