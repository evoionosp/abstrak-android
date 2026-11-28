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
import org.evoionosp.abstrak.data.library.local.db.AbstrakDatabase
import org.evoionosp.abstrak.data.library.remote.api.AudiobookshelfLibraryApiService
import org.evoionosp.abstrak.data.library.remote.api.AudiobookshelfLibraryServiceFactory
import org.evoionosp.abstrak.data.session.withTransactionIfOwned
import org.evoionosp.abstrak.domain.bookmark.model.Bookmark
import org.evoionosp.abstrak.domain.bookmark.repository.BookmarkRepository
import org.evoionosp.abstrak.domain.bookmark.repository.BookmarkSyncResult
import org.evoionosp.abstrak.domain.connectivity.ConnectivityObserver
import org.evoionosp.abstrak.domain.session.SessionOwnership
import org.evoionosp.abstrak.domain.time.WallClock
import retrofit2.HttpException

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

        /**
         * Hides the bookmark and queues the delete, even for one the server may not have yet: its
         * create could be on the way, and a delete the server doesn't need just finds nothing.
         */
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
                val service = serviceFactory.create(baseUrl)
                val authorization = "Bearer $accessToken"
                // a change made while a pass runs goes out in the next one
                for (pass in 1..MAX_SEND_PASSES) {
                    val pending = bookmarkDao.getPending()
                    if (pending.isEmpty()) break
                    for (row in pending) {
                        // a change made under another sign-in isn't this session's to send
                        if (!sessionOwnership.isCurrent(accessToken)) return@withContext BookmarkSyncResult.SIGNED_OUT
                        when (send(service, authorization, row)) {
                            SendOutcome.SETTLED -> Unit
                            SendOutcome.RETRY -> return@withContext BookmarkSyncResult.RETRY
                            SendOutcome.SIGNED_OUT -> return@withContext BookmarkSyncResult.SIGNED_OUT
                        }
                    }
                }
                when {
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
                        .meBookmarks("Bearer $accessToken")
                        .bookmarks
                        .orEmpty()
                        .mapNotNull { it.toServerBookmark() }
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: HttpException) {
                    return if (exception.code() == 401) BookmarkSyncResult.SIGNED_OUT else BookmarkSyncResult.RETRY
                } catch (_: IOException) {
                    return BookmarkSyncResult.RETRY
                } catch (_: RuntimeException) {
                    return BookmarkSyncResult.RETRY
                }
            // the user's bookmarks as of a session that has since ended (signed out, or someone else
            // signed in) stay out of the database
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
                } catch (_: IOException) {
                    return SendOutcome.RETRY
                } catch (_: RuntimeException) {
                    return SendOutcome.RETRY
                }
            return settle(row, status)
        }

        /**
         * What a reply means for the row. A 401 ends the run signed out, and a server error or an
         * unexpected reply leaves the change queued. A reply that can never turn into a success
         * settles it: a create for a book the server lost or keeps from the user, a rename of a
         * bookmark deleted elsewhere, or a delete of one already gone.
         */
        private suspend fun settle(
            row: BookmarkEntity,
            status: Int,
        ): SendOutcome {
            val state = row.syncState.name
            when {
                status in 200..299 && row.syncState == BookmarkSyncState.PENDING_DELETE -> {
                    bookmarkDao.deleteIfUnchanged(row.audiobookId, row.timeSeconds, state, row.changedAtMillis)
                }

                status in 200..299 -> {
                    bookmarkDao.markSyncedIfUnchanged(row.audiobookId, row.timeSeconds, state, row.changedAtMillis)
                }

                status == 401 -> {
                    return SendOutcome.SIGNED_OUT
                }

                status == 400 && row.syncState == BookmarkSyncState.PENDING_RENAME -> {
                    // the server can't take this title; the next read brings back its own
                    bookmarkDao.markSyncedIfUnchanged(row.audiobookId, row.timeSeconds, state, row.changedAtMillis)
                }

                status in SETTLING_FAILURES -> {
                    bookmarkDao.deleteIfUnchanged(row.audiobookId, row.timeSeconds, state, row.changedAtMillis)
                }

                else -> {
                    return SendOutcome.RETRY
                }
            }
            return SendOutcome.SETTLED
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
