package org.evoionosp.abstrak.domain.bookmark.repository

import kotlinx.coroutines.flow.Flow
import org.evoionosp.abstrak.domain.bookmark.model.Bookmark

/** How a run of sending (and reading) bookmarks went. */
enum class BookmarkSyncResult {
    DONE,

    /** The server couldn't be reached or failed; changes made on the device stay queued. */
    RETRY,

    /** No one is signed in, or the server turned the session down. */
    SIGNED_OUT,
}

/**
 * The listener's bookmarks, kept on the device first: every change saves at once, offline too,
 * and waits to be sent to the server ([sync]).
 */
interface BookmarkRepository {
    /** A book's bookmarks in order through the book, leaving out ones waiting to be deleted. */
    fun observeBookmarks(audiobookId: String): Flow<List<Bookmark>>

    /** The book's bookmark at [timeSeconds], unless it is waiting to be deleted. */
    suspend fun getBookmark(
        audiobookId: String,
        timeSeconds: Double,
    ): Bookmark?

    /** Saves [bookmark] to be sent to the server; false, saving nothing, when its second already has one. */
    suspend fun addBookmark(bookmark: Bookmark): Boolean

    suspend fun renameBookmark(
        audiobookId: String,
        timeSeconds: Double,
        title: String,
    )

    suspend fun deleteBookmark(
        audiobookId: String,
        timeSeconds: Double,
    )

    /** Brings back a bookmark the listener just deleted (Undo). */
    suspend fun restoreBookmark(bookmark: Bookmark)

    /** Whether any change made on the device is still waiting to reach the server. */
    suspend fun hasPendingChanges(): Boolean

    /**
     * Sends the changes made on the device to the server, oldest first, then, with [pull] and
     * once all of them went through, reads every bookmark back from it.
     */
    suspend fun sync(
        baseUrl: String,
        accessToken: String,
        pull: Boolean,
    ): BookmarkSyncResult
}
