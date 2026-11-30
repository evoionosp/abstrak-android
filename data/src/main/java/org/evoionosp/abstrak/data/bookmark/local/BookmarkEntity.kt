package org.evoionosp.abstrak.data.bookmark.local

import androidx.room.Entity
import androidx.room.Index
import org.evoionosp.abstrak.domain.bookmark.model.Bookmark

enum class BookmarkSyncState {
    SYNCED,
    PENDING_CREATE,
    PENDING_RENAME,
    PENDING_DELETE,
}

/** [timeSeconds] stays exactly as the server sent it: the server matches the second exactly. */
@Entity(
    tableName = "bookmarks",
    primaryKeys = ["audiobookId", "timeSeconds"],
    indices = [Index(value = ["syncState"])],
)
data class BookmarkEntity(
    val audiobookId: String,
    val timeSeconds: Double,
    val title: String,
    val createdAtMillis: Long,
    val syncState: BookmarkSyncState,
    /** Pending changes go out oldest first, and a sent change only counts when this still matches. */
    val changedAtMillis: Long,
)

internal fun BookmarkEntity.toDomain(): Bookmark =
    Bookmark(
        audiobookId = audiobookId,
        timeSeconds = timeSeconds,
        title = title,
        createdAtMillis = createdAtMillis,
    )
