package org.evoionosp.abstrak.domain.bookmark.usecase

import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.floor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withTimeoutOrNull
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

    /** That second already has a bookmark; nothing was added. */
    data class AlreadyBookmarked(
        override val bookmark: Bookmark,
    ) : AddBookmarkResult

    /** The device couldn't store it (a full disk, say); nothing was added. */
    data class Failed(
        override val bookmark: Bookmark,
    ) : AddBookmarkResult
}

/**
 * Bookmarks the whole second a position falls in (Audiobookshelf knows a bookmark by its second),
 * titled after the chapter and how far into it, and queues it for the server.
 */
class AddBookmarkUseCase
    @Inject
    constructor(
        private val repository: BookmarkRepository,
        private val scheduler: BookmarkSyncScheduler,
        private val clock: WallClock,
    ) {
        suspend operator fun invoke(
            audiobookId: String,
            bookTitle: String,
            chapters: List<AudiobookChapter>,
            positionSeconds: Double,
        ): AddBookmarkResult {
            val timeSeconds = floor(positionSeconds.coerceAtLeast(0.0))
            repository.getBookmark(audiobookId, timeSeconds)?.let { return AddBookmarkResult.AlreadyBookmarked(it) }
            val bookmark =
                Bookmark(
                    audiobookId = audiobookId,
                    timeSeconds = timeSeconds,
                    title = BookmarkTitles.default(timeSeconds, chapters, bookTitle),
                    createdAtMillis = clock.nowMillis(),
                )
            val added =
                try {
                    repository.addBookmark(bookmark)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    return AddBookmarkResult.Failed(bookmark)
                }
            if (!added) {
                return AddBookmarkResult.AlreadyBookmarked(repository.getBookmark(audiobookId, timeSeconds) ?: bookmark)
            }
            scheduler.schedule()
            return AddBookmarkResult.Added(bookmark)
        }
    }

/** Renames a bookmark; a blank or unchanged title changes nothing. */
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

/**
 * Brings the device's bookmarks in line with the server: sends what changed here, then reads
 * everything back. When the server can't be reached, the changes wait for the background sync.
 */
@Singleton
class RefreshBookmarksUseCase
    @Inject
    constructor(
        private val syncBookmarks: SyncBookmarksUseCase,
        private val schedulePendingSync: SchedulePendingBookmarkSyncUseCase,
        private val getCurrentSession: GetCurrentSessionUseCase,
        private val clock: WallClock = WallClock(System::currentTimeMillis),
    ) {
        /**
         * The last pull that went through, and the sign-in it was for: the whole user comes down with
         * it, so not on every screen. A new sign-in (another account's, whose table was just emptied,
         * or the same one's again) reads its bookmarks at once.
         */
        @Volatile
        private var lastPull: Pair<String?, Long>? = null

        /**
         * Sends queued changes, and reads changes made elsewhere unless this sign-in did that in the
         * last [PULL_INTERVAL_MILLIS].
         */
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
