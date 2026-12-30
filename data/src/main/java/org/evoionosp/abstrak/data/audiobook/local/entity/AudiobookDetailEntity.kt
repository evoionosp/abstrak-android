package org.evoionosp.abstrak.data.audiobook.local.entity
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "audiobook_details",
    indices = [Index(value = ["libraryId"])],
)
data class AudiobookDetailEntity(
    @PrimaryKey val audiobookId: String,
    val libraryId: String,
    val title: String,
    val author: String,
    val coverUrl: String,
    val series: String?,
    val durationInSeconds: Long?,
    val description: String?,
    val refreshedAtMillis: Long,
    val subtitle: String? = null,
    val narrators: List<String> = emptyList(),
    val seriesName: String? = null,
    val seriesSequence: String? = null,
    val genres: List<String> = emptyList(),
    val publishedYear: String? = null,
    val language: String? = null,
    val sizeBytes: Long? = null,
    /** When the server last changed the book these details are of; null for details kept before it was. */
    val updatedAtMillis: Long? = null,
)
