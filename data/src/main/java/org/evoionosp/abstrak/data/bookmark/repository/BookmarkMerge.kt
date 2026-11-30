package org.evoionosp.abstrak.data.bookmark.repository

import org.evoionosp.abstrak.data.bookmark.local.BookmarkEntity
import org.evoionosp.abstrak.data.bookmark.local.BookmarkSyncState
import org.evoionosp.abstrak.data.bookmark.remote.dto.BookmarkDto

data class ServerBookmark(
    val audiobookId: String,
    val timeSeconds: Double,
    val title: String,
    val createdAtMillis: Long,
)

internal fun BookmarkDto.toServerBookmark(): ServerBookmark? {
    val audiobookId = libraryItemId?.takeIf { it.isNotBlank() } ?: return null
    val time = time?.takeIf { it.isFinite() && it >= 0.0 } ?: return null
    return ServerBookmark(audiobookId, time, title.orEmpty(), createdAt ?: 0L)
}

data class BookmarkMergeResult(
    val upserts: List<BookmarkEntity>,
    val deletes: List<BookmarkEntity>,
)

/**
 * Lays the server's list over the device's. The server's copy replaces synced bookmarks; pending changes win,
 * but only a pending create survives the server no longer listing its bookmark.
 */
object BookmarkMerge {
    fun merge(
        local: List<BookmarkEntity>,
        server: List<ServerBookmark>,
        nowMillis: Long,
    ): BookmarkMergeResult {
        val localByKey = local.associateBy { it.audiobookId to it.timeSeconds }
        val serverByKey = server.associateBy { it.audiobookId to it.timeSeconds }
        val upserts =
            serverByKey.values.mapNotNull { remote ->
                val existing = localByKey[remote.audiobookId to remote.timeSeconds]
                when {
                    existing == null -> {
                        remote.toSyncedEntity(changedAtMillis = nowMillis)
                    }

                    existing.syncState != BookmarkSyncState.SYNCED -> {
                        null
                    }

                    existing.title == remote.title && existing.createdAtMillis == remote.createdAtMillis -> {
                        null
                    }

                    else -> {
                        remote.toSyncedEntity(changedAtMillis = existing.changedAtMillis)
                    }
                }
            }
        val deletes =
            local.filter { existing ->
                (existing.audiobookId to existing.timeSeconds) !in serverByKey &&
                    existing.syncState != BookmarkSyncState.PENDING_CREATE
            }
        return BookmarkMergeResult(upserts, deletes)
    }

    private fun ServerBookmark.toSyncedEntity(changedAtMillis: Long) =
        BookmarkEntity(
            audiobookId = audiobookId,
            timeSeconds = timeSeconds,
            title = title,
            createdAtMillis = createdAtMillis,
            syncState = BookmarkSyncState.SYNCED,
            changedAtMillis = changedAtMillis,
        )
}
