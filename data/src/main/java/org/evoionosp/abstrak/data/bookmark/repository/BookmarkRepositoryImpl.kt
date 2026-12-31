package org.evoionosp.abstrak.data.bookmark.repository

import java.io.IOException
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.evoionosp.abstrak.data.bookmark.local.BookmarkDao
import org.evoionosp.abstrak.data.bookmark.local.BookmarkEntity
import org.evoionosp.abstrak.data.bookmark.local.BookmarkSyncState
import org.evoionosp.abstrak.data.bookmark.local.toDomain
import org.evoionosp.abstrak.data.bookmark.remote.bookmarkTimePathValue
import org.evoionosp.abstrak.data.bookmark.remote.dto.BookmarkRequestDto
import org.evoionosp.abstrak.data.diagnostics.causeClasses
import org.evoionosp.abstrak.data.library.local.db.AbstrakDatabase
import org.evoionosp.abstrak.data.library.remote.api.AudiobookshelfLibraryApiService
import org.evoionosp.abstrak.data.library.remote.api.AudiobookshelfLibraryServiceFactory
import org.evoionosp.abstrak.data.network.bearer
import org.evoionosp.abstrak.data.session.withTransactionIfOwned
import org.evoionosp.abstrak.domain.bookmark.model.Bookmark
import org.evoionosp.abstrak.domain.bookmark.repository.BookmarkRepository
import org.evoionosp.abstrak.domain.bookmark.repository.BookmarkSyncResult
import org.evoionosp.abstrak.domain.connectivity.ConnectivityObserver
import org.evoionosp.abstrak.domain.session.AccountDataLock
import org.evoionosp.abstrak.domain.session.SessionOwnership
import org.evoionosp.abstrak.domain.time.WallClock
import retrofit2.HttpException
import timber.log.Timber

@Singleton
class BookmarkRepositoryImpl
    @Inject
    constructor(
        private val database: AbstrakDatabase,
        private val bookmarkDao: BookmarkDao,
        private val serviceFactory: AudiobookshelfLibraryServiceFactory,
        private val connectivityObserver: ConnectivityObserver,
        private val clock: WallClock,
        @param:Named("io") private val ioDispatcher: CoroutineDispatcher,
        private val sessionOwnership: SessionOwnership,
        private val accountDataLock: AccountDataLock,
    ) : BookmarkRepository {
        /** Local changes read and then write a row; one at a time keeps two from losing each other. */
        private val localChanges = Mutex()

        override fun observeBookmarks(audiobookId: String): Flow<List<Bookmark>> =
            bookmarkDao.observeVisible(audiobookId).map { rows -> rows.map { it.toDomain() } }

        override suspend fun getBookmark(
            audiobookId: String,
            timeSeconds: Double,
        ): Bookmark? =
            withContext(ioDispatcher) {
                bookmarkDao
                    .get(
                        audiobookId,
                        timeSeconds,
                    )?.takeIf { it.syncState != BookmarkSyncState.PENDING_DELETE }
                    ?.toDomain()
            }

        override suspend fun addBookmark(bookmark: Bookmark): Boolean =
            change {
                val existing = bookmarkDao.get(bookmark.audiobookId, bookmark.timeSeconds)
                when {
                    existing == null -> {
                        bookmarkDao.upsert(
                            bookmark.toEntity(BookmarkSyncState.PENDING_CREATE, changedAtMillis = stamp(null)),
                        )
                        true
                    }

                    existing.syncState == BookmarkSyncState.PENDING_DELETE -> {
                        bookmarkDao.upsert(
                            existing.copy(
                                title = bookmark.title,
                                createdAtMillis = bookmark.createdAtMillis,
                                syncState = BookmarkSyncState.PENDING_CREATE,
                                changedAtMillis = stamp(existing),
                            ),
                        )
                        true
                    }

                    else -> {
                        false
                    }
                }
            }

        override suspend fun renameBookmark(
            audiobookId: String,
            timeSeconds: Double,
            title: String,
        ) {
            change {
                val existing = bookmarkDao.get(audiobookId, timeSeconds) ?: return@change
                val state =
                    when (existing.syncState) {
                        BookmarkSyncState.PENDING_DELETE -> return@change
                        BookmarkSyncState.PENDING_CREATE -> BookmarkSyncState.PENDING_CREATE
                        BookmarkSyncState.SYNCED, BookmarkSyncState.PENDING_RENAME -> BookmarkSyncState.PENDING_RENAME
                    }
                bookmarkDao.upsert(existing.copy(title = title, syncState = state, changedAtMillis = stamp(existing)))
            }
        }

        /** Hides the bookmark and queues the delete, even before the server has it: its create could be on the way. */
        override suspend fun deleteBookmark(
            audiobookId: String,
            timeSeconds: Double,
        ) {
            change {
                val existing = bookmarkDao.get(audiobookId, timeSeconds) ?: return@change
                if (existing.syncState == BookmarkSyncState.PENDING_DELETE) return@change
                bookmarkDao.upsert(
                    existing.copy(syncState = BookmarkSyncState.PENDING_DELETE, changedAtMillis = stamp(existing)),
                )
            }
        }

        /** Sends the bookmark again as a create, which also restores its title if the server still has it. */
        override suspend fun restoreBookmark(bookmark: Bookmark) {
            change {
                val existing = bookmarkDao.get(bookmark.audiobookId, bookmark.timeSeconds)
                when {
                    existing == null -> {
                        bookmarkDao.upsert(
                            bookmark.toEntity(BookmarkSyncState.PENDING_CREATE, changedAtMillis = stamp(null)),
                        )
                    }

                    existing.syncState == BookmarkSyncState.PENDING_DELETE -> {
                        bookmarkDao.upsert(
                            existing.copy(
                                title = bookmark.title,
                                syncState = BookmarkSyncState.PENDING_CREATE,
                                changedAtMillis = stamp(existing),
                            ),
                        )
                    }

                    else -> {
                        Unit
                    }
                }
            }
        }

        override suspend fun hasPendingChanges(): Boolean = withContext(ioDispatcher) { bookmarkDao.hasPending() }

        override suspend fun sync(
            baseUrl: String,
            accessToken: String,
            pull: Boolean,
        ): BookmarkSyncResult =
            withContext(ioDispatcher) {
                if (!connectivityObserver.isConnected()) return@withContext BookmarkSyncResult.RETRY
                var settled = 0
                val result = sendAndPull(baseUrl, accessToken, pull) { settled++ }
                val stillQueued = bookmarkDao.getPending().size
                if (settled > 0 || stillQueued > 0) {
                    Timber.i("Bookmark sync %s: %d sent or settled, %d still queued", result, settled, stillQueued)
                }
                result
            }

        private suspend fun sendAndPull(
            baseUrl: String,
            accessToken: String,
            pull: Boolean,
            onSettled: () -> Unit,
        ): BookmarkSyncResult {
            val service = serviceFactory.create(baseUrl)
            val authorization = bearer(accessToken)
            // a change made while a pass runs goes out in the next one
            for (pass in 1..MAX_SEND_PASSES) {
                val pending = bookmarkDao.getPending()
                if (pending.isEmpty()) break
                for (row in pending) {
                    // a change made under another sign-in isn't this session's to send
                    if (!sessionOwnership.isCurrent(accessToken)) return BookmarkSyncResult.SIGNED_OUT
                    when (send(service, authorization, accessToken, row)) {
                        SendOutcome.SETTLED -> onSettled()
                        SendOutcome.RETRY -> return BookmarkSyncResult.RETRY
                        SendOutcome.SIGNED_OUT -> return BookmarkSyncResult.SIGNED_OUT
                    }
                }
            }
            return when {
                pull -> pullFromServer(service, accessToken)
                bookmarkDao.hasPending() -> BookmarkSyncResult.RETRY
                else -> BookmarkSyncResult.DONE
            }
        }

        private suspend fun pullFromServer(
            service: AudiobookshelfLibraryApiService,
            accessToken: String,
        ): BookmarkSyncResult {
            val server =
                try {
                    service
                        .meBookmarks(bearer(accessToken))
                        .bookmarks
                        .orEmpty()
                        .mapNotNull { it.toServerBookmark() }
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: HttpException) {
                    if (exception.code() == 401) {
                        Timber.d("Reading the bookmarks failed with HTTP 401")
                        return BookmarkSyncResult.SIGNED_OUT
                    }
                    Timber.w("Reading the bookmarks failed with HTTP %d", exception.code())
                    return BookmarkSyncResult.RETRY
                } catch (exception: IOException) {
                    Timber.d("Reading the bookmarks failed: no connection (%s)", exception.causeClasses())
                    return BookmarkSyncResult.RETRY
                } catch (exception: RuntimeException) {
                    Timber.e(exception, "Reading the bookmarks failed")
                    return BookmarkSyncResult.RETRY
                }
            localChanges.withLock {
                database.withTransactionIfOwned(sessionOwnership, accessToken) {
                    val merge = BookmarkMerge.merge(bookmarkDao.getAll(), server, clock.nowMillis())
                    if (merge.deletes.isNotEmpty()) bookmarkDao.deleteAll(merge.deletes)
                    if (merge.upserts.isNotEmpty()) bookmarkDao.upsertAll(merge.upserts)
                }
            } ?: return BookmarkSyncResult.SIGNED_OUT
            return BookmarkSyncResult.DONE
        }

        private suspend fun send(
            service: AudiobookshelfLibraryApiService,
            authorization: String,
            accessToken: String,
            row: BookmarkEntity,
        ): SendOutcome {
            val status =
                try {
                    when (row.syncState) {
                        BookmarkSyncState.SYNCED -> {
                            return SendOutcome.SETTLED
                        }

                        BookmarkSyncState.PENDING_CREATE -> {
                            service.createBookmark(
                                authorization,
                                row.audiobookId,
                                BookmarkRequestDto(row.timeSeconds, row.title),
                            )
                            SUCCESS
                        }

                        BookmarkSyncState.PENDING_RENAME -> {
                            service.updateBookmark(
                                authorization,
                                row.audiobookId,
                                BookmarkRequestDto(row.timeSeconds, row.title),
                            )
                            SUCCESS
                        }

                        BookmarkSyncState.PENDING_DELETE -> {
                            service
                                .deleteBookmark(
                                    authorization,
                                    row.audiobookId,
                                    bookmarkTimePathValue(row.timeSeconds),
                                ).code()
                        }
                    }
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: HttpException) {
                    exception.code()
                } catch (exception: IOException) {
                    Timber.d(
                        "Sending a bookmark of %s failed: no connection (%s)",
                        row.audiobookId,
                        exception.causeClasses(),
                    )
                    return SendOutcome.RETRY
                } catch (exception: RuntimeException) {
                    Timber.e(exception, "Sending a bookmark of %s failed", row.audiobookId)
                    return SendOutcome.RETRY
                }
            return settle(row, status, accessToken)
        }

        private suspend fun settle(
            row: BookmarkEntity,
            status: Int,
            accessToken: String,
        ): SendOutcome =
            accountDataLock.withLock {
                database.withTransactionIfOwned(sessionOwnership, accessToken) {
                    val state = row.syncState.name
                    when {
                        status in 200..299 && row.syncState == BookmarkSyncState.PENDING_DELETE -> {
                            bookmarkDao.deleteIfUnchanged(row.audiobookId, row.timeSeconds, state, row.changedAtMillis)
                        }

                        status in 200..299 -> {
                            bookmarkDao.markSyncedIfUnchanged(
                                row.audiobookId,
                                row.timeSeconds,
                                state,
                                row.changedAtMillis,
                            )
                        }

                        status == 401 -> {
                            Timber.d("Sending a bookmark of %s failed with HTTP 401", row.audiobookId)
                            return@withTransactionIfOwned SendOutcome.SIGNED_OUT
                        }

                        status == 400 && row.syncState == BookmarkSyncState.PENDING_RENAME -> {
                            // the server can't take this title; the next read brings back its own
                            Timber.d("The server turned down a bookmark title of %s (HTTP 400)", row.audiobookId)
                            bookmarkDao.markSyncedIfUnchanged(
                                row.audiobookId,
                                row.timeSeconds,
                                state,
                                row.changedAtMillis,
                            )
                        }

                        status in SETTLING_FAILURES -> {
                            Timber.d("A queued bookmark change of %s settled with HTTP %d", row.audiobookId, status)
                            bookmarkDao.deleteIfUnchanged(row.audiobookId, row.timeSeconds, state, row.changedAtMillis)
                        }

                        else -> {
                            Timber.w(
                                "Sending a bookmark of %s failed with HTTP %d; it stays queued",
                                row.audiobookId,
                                status,
                            )
                            return@withTransactionIfOwned SendOutcome.RETRY
                        }
                    }
                    SendOutcome.SETTLED
                } ?: SendOutcome.SIGNED_OUT
            }

        private suspend fun <T> change(block: suspend () -> T): T =
            withContext(ioDispatcher) {
                localChanges.withLock { block() }
            }

        /** A change stamp later than the row's last, even within the same millisecond. */
        private fun stamp(existing: BookmarkEntity?): Long {
            val now = clock.nowMillis()
            return if (existing == null) now else maxOf(now, existing.changedAtMillis + 1)
        }

        private fun Bookmark.toEntity(
            state: BookmarkSyncState,
            changedAtMillis: Long,
        ) = BookmarkEntity(
            audiobookId = audiobookId,
            timeSeconds = timeSeconds,
            title = title,
            createdAtMillis = createdAtMillis,
            syncState = state,
            changedAtMillis = changedAtMillis,
        )

        private enum class SendOutcome {
            SETTLED,
            RETRY,
            SIGNED_OUT,
        }

        private companion object {
            const val MAX_SEND_PASSES = 3
            const val SUCCESS = 200

            /** Replies that will never succeed on a retry: bad request, no access, no such book or bookmark. */
            val SETTLING_FAILURES = setOf(400, 403, 404)
        }
    }
