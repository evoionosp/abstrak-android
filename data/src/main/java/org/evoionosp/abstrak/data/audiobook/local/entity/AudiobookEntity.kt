package org.evoionosp.abstrak.data.audiobook.local.entity
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "audiobooks",
    indices = [
        Index(value = ["libraryId"]),
        Index(value = ["libraryId", "title"]),
    ],
)
data class AudiobookEntity(
    @PrimaryKey val id: String,
    val libraryId: String,
    val title: String,
    val author: String,
    val coverUrl: String,
    val series: String?,
    val durationInSeconds: Long?,
    val hasAudio: Boolean = true,
    /** When the server last changed the book, as the sync found it; null for a book synced before it was kept. */
    val updatedAtMillis: Long? = null,
    /** When the book was added to the server's library; null for a book synced before it was kept. */
    val addedAtMillis: Long? = null,
)
