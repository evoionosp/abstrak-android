package org.evoionosp.abstrak.data.audiobook.local.entity
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Where the signed-in account is in a book, one row per book: this device's latest save or the server's record,
 * whichever is newer. Continue Listening, the catalog's places and Book Details read it, offline too.
 */
@Entity(tableName = "book_progress")
data class BookProgressEntity(
    @PrimaryKey val audiobookId: String,
    val currentTimeSeconds: Double,
    val durationSeconds: Double?,
    /** How far through the book, from 0 to 1, as the server keeps it: 1 once finished. */
    val progress: Double,
    val isFinished: Boolean,
    val finishedAtMillis: Long?,
    /** When this place was recorded, on its recorder's clock (epoch ms): what merges compare. */
    val lastUpdateMillis: Long,
    /** Taken off Continue Listening on the server until the place moves (`hideFromContinueListening`). */
    val hiddenFromContinueListening: Boolean = false,
)
