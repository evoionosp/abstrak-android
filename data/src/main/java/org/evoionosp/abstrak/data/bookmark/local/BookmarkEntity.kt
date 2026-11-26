package org.evoionosp.abstrak.data.bookmark.local

import androidx.room.Entity
import androidx.room.Index
import org.evoionosp.abstrak.domain.bookmark.model.Bookmark

/** Where a bookmark stands with the server. */
enum class BookmarkSyncState {
    SYNCED,

    /** Made on the device; a POST, which the server treats as create-or-retitle, sends it. */
    PENDING_CREATE,

    /** Renamed on the device; a PATCH sends the new title. */
    PENDING_RENAME,

    /** Deleted on the device and hidden; a DELETE removes it from the server. */
    PENDING_DELETE,
}

/**
 * A bookmark, known like on the server by its book and [timeSeconds], kept exactly as the server
 * sent it, since the server matches the second exactly.
 */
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
    /** When it last changed on the device: pending changes go out oldest first, and a sent change only counts when this still matches. */
    val changedAtMillis: Long,
)

internal fun BookmarkEntity.toDomain(): Bookmark =
    Bookmark(
        audiobookId = audiobookId,
        timeSeconds = timeSeconds,
        title = title,
        createdAtMillis = createdAtMillis,
    )
