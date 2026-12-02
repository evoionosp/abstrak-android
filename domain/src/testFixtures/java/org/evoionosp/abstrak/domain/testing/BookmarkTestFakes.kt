package org.evoionosp.abstrak.domain.testing

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import org.evoionosp.abstrak.domain.bookmark.model.Bookmark
import org.evoionosp.abstrak.domain.bookmark.repository.BookmarkRepository
import org.evoionosp.abstrak.domain.bookmark.repository.BookmarkSyncResult
import org.evoionosp.abstrak.domain.bookmark.sync.BookmarkSyncScheduler

class FakeBookmarkRepository(
    initial: List<Bookmark> = emptyList(),
) : BookmarkRepository {
    val bookmarks = MutableStateFlow(initial)
    var pendingChanges = false
    var syncResult = BookmarkSyncResult.DONE
    val syncCalls = mutableListOf<SyncCall>()

    data class SyncCall(
        val baseUrl: String,
        val accessToken: String,
        val pull: Boolean,
    )

    override fun observeBookmarks(audiobookId: String): Flow<List<Bookmark>> =
        bookmarks.map { all -> all.filter { it.audiobookId == audiobookId }.sortedBy { it.timeSeconds } }

    override suspend fun getBookmark(
        audiobookId: String,
        timeSeconds: Double,
    ): Bookmark? = bookmarks.value.firstOrNull { it.audiobookId == audiobookId && it.timeSeconds == timeSeconds }

    /** When set, adding a bookmark throws it, as a device that can't store one does. */
    var addFailsWith: Exception? = null

    override suspend fun addBookmark(bookmark: Bookmark): Boolean {
        addFailsWith?.let { throw it }
        if (getBookmark(bookmark.audiobookId, bookmark.timeSeconds) != null) return false
        bookmarks.value = bookmarks.value + bookmark
        pendingChanges = true
        return true
    }

    override suspend fun renameBookmark(
        audiobookId: String,
        timeSeconds: Double,
        title: String,
    ) {
        bookmarks.value =
            bookmarks.value.map {
                if (it.audiobookId == audiobookId && it.timeSeconds == timeSeconds) it.copy(title = title) else it
            }
        pendingChanges = true
    }

    override suspend fun deleteBookmark(
        audiobookId: String,
        timeSeconds: Double,
    ) {
        bookmarks.value = bookmarks.value.filterNot { it.audiobookId == audiobookId && it.timeSeconds == timeSeconds }
        pendingChanges = true
    }

    override suspend fun restoreBookmark(bookmark: Bookmark) {
        if (getBookmark(bookmark.audiobookId, bookmark.timeSeconds) ==
            null
        ) {
            bookmarks.value = bookmarks.value + bookmark
        }
        pendingChanges = true
    }

    override suspend fun hasPendingChanges(): Boolean = pendingChanges

    override suspend fun sync(
        baseUrl: String,
        accessToken: String,
        pull: Boolean,
    ): BookmarkSyncResult {
        syncCalls += SyncCall(baseUrl, accessToken, pull)
        if (syncResult == BookmarkSyncResult.DONE) pendingChanges = false
        return syncResult
    }
}

class FakeBookmarkSyncScheduler : BookmarkSyncScheduler {
    var scheduled = 0
    var scheduledNow = 0

    override fun schedule() {
        scheduled++
    }

    override fun scheduleNow() {
        scheduledNow++
    }
}
