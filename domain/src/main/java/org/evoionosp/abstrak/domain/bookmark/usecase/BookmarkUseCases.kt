package org.evoionosp.abstrak.domain.bookmark.usecase

import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.floor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withTimeoutOrNull
import org.evoionosp.abstrak.domain.audiobook.ShownNames
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.bookmark.model.Bookmark
import org.evoionosp.abstrak.domain.bookmark.model.BookmarkTitles
import org.evoionosp.abstrak.domain.bookmark.repository.BookmarkRepository
import org.evoionosp.abstrak.domain.bookmark.repository.BookmarkSyncResult
import org.evoionosp.abstrak.domain.bookmark.sync.BookmarkSyncScheduler
import org.evoionosp.abstrak.domain.bookmark.sync.PendingBookmarksFlusher
import org.evoionosp.abstrak.domain.session.usecase.GetCurrentSessionUseCase
import org.evoionosp.abstrak.domain.time.WallClock

class ObserveBookmarksUseCase
    @Inject
    constructor(
        private val repository: BookmarkRepository,
    ) {
        operator fun invoke(audiobookId: String): Flow<List<Bookmark>> = repository.observeBookmarks(audiobookId)
    }

sealed interface AddBookmarkResult {
    val bookmark: Bookmark

    data class Added(
        override val bookmark: Bookmark,
    ) : AddBookmarkResult

    data class AlreadyBookmarked(
        override val bookmark: Bookmark,
    ) : AddBookmarkResult

    /** The device couldn't store it (a full disk, say); nothing was added. [cause] is for the caller to log. */
    data class Failed(
        override val bookmark: Bookmark,
        val cause: Throwable,
    ) : AddBookmarkResult
}

/** Bookmarks the whole second a position falls in: Audiobookshelf knows a bookmark by its second. */
class AddBookmarkUseCase
    @Inject
    constructor(
        private val repository: BookmarkRepository,
        private val scheduler: BookmarkSyncScheduler,
        private val clock: WallClock,
        private val names: ShownNames,
    ) {
        suspend operator fun invoke(
            audiobookId: String,
            bookTitle: String?,
            chapters: List<AudiobookChapter>,
            positionSeconds: Double,
        ): AddBookmarkResult {
            val timeSeconds = floor(positionSeconds.coerceAtLeast(0.0))
            repository.getBookmark(audiobookId, timeSeconds)?.let { return AddBookmarkResult.AlreadyBookmarked(it) }
            val bookmark =
                Bookmark(
                    audiobookId = audiobookId,
                    timeSeconds = timeSeconds,
                    title = BookmarkTitles.default(timeSeconds, chapters.named(), names.title(bookTitle)),
                    createdAtMillis = clock.nowMillis(),
                )
            val added =
                try {
                    repository.addBookmark(bookmark)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    return AddBookmarkResult.Failed(bookmark, e)
                }
            if (!added) {
                return AddBookmarkResult.AlreadyBookmarked(repository.getBookmark(audiobookId, timeSeconds) ?: bookmark)
            }
            scheduler.schedule()
            return AddBookmarkResult.Added(bookmark)
        }

        /** The name is saved, and other apps show it too, so it has what this one shows for a chapter without a title. */
        private fun List<AudiobookChapter>.named(): List<AudiobookChapter> =
            mapIndexed { index, chapter -> chapter.copy(title = names.chapter(chapter.title, index)) }
    }

class RenameBookmarkUseCase
    @Inject
    constructor(
        private val repository: BookmarkRepository,
        private val scheduler: BookmarkSyncScheduler,
    ) {
        suspend operator fun invoke(
            bookmark: Bookmark,
            title: String,
        ) {
            val newTitle = title.trim()
            if (newTitle.isEmpty() || newTitle == bookmark.title) return
            repository.renameBookmark(bookmark.audiobookId, bookmark.timeSeconds, newTitle)
            scheduler.schedule()
        }
    }

class DeleteBookmarkUseCase
    @Inject
    constructor(
        private val repository: BookmarkRepository,
        private val scheduler: BookmarkSyncScheduler,
    ) {
        suspend operator fun invoke(bookmark: Bookmark) {
            repository.deleteBookmark(bookmark.audiobookId, bookmark.timeSeconds)
            scheduler.schedule()
        }
    }

/** Undoes a delete. */
class RestoreBookmarkUseCase
    @Inject
    constructor(
        private val repository: BookmarkRepository,
        private val scheduler: BookmarkSyncScheduler,
    ) {
        suspend operator fun invoke(bookmark: Bookmark) {
            repository.restoreBookmark(bookmark)
            scheduler.schedule()
        }
    }

@Singleton
class RefreshBookmarksUseCase
    @Inject
    constructor(
        private val syncBookmarks: SyncBookmarksUseCase,
        private val schedulePendingSync: SchedulePendingBookmarkSyncUseCase,
        private val getCurrentSession: GetCurrentSessionUseCase,
        private val clock: WallClock = WallClock(System::currentTimeMillis),
    ) {
        /** The last pull that went through (sign-in, time); a pull fetches the whole user, so not on every screen. */
        @Volatile
        private var lastPull: Pair<String?, Long>? = null

        /** Sends queued changes, and pulls unless this sign-in pulled in the last [PULL_INTERVAL_MILLIS]. */
        suspend operator fun invoke(): BookmarkSyncResult {
            val now = clock.nowMillis()
            val signIn = getCurrentSession()?.signInKey
            val pull =
                lastPull?.let { (pulledFor, at) -> pulledFor != signIn || now - at >= PULL_INTERVAL_MILLIS } ?: true
            val result = syncBookmarks(pull = pull)
            if (pull && result == BookmarkSyncResult.DONE) lastPull = signIn to now
            if (result == BookmarkSyncResult.RETRY) schedulePendingSync()
            return result
        }

        private companion object {
            const val PULL_INTERVAL_MILLIS = 30_000L
        }
    }

class SchedulePendingBookmarkSyncUseCase
    @Inject
    constructor(
        private val repository: BookmarkRepository,
        private val scheduler: BookmarkSyncScheduler,
    ) {
        /** Schedules sending queued bookmark changes, if any; [immediately] skips a retry's backoff. */
        suspend operator fun invoke(immediately: Boolean = false) {
            if (!repository.hasPendingChanges()) return
            if (immediately) scheduler.scheduleNow() else scheduler.schedule()
        }
    }

/** Gives the changes still queued a few seconds to reach the server before signing out wipes them. */
class SendPendingBookmarksBeforeSignOut
    @Inject
    constructor(
        private val syncBookmarks: SyncBookmarksUseCase,
    ) : PendingBookmarksFlusher {
        override suspend fun flush() {
            withTimeoutOrNull(FLUSH_TIMEOUT_MS) { syncBookmarks(pull = false) }
        }

        private companion object {
            const val FLUSH_TIMEOUT_MS = 5_000L
        }
    }
