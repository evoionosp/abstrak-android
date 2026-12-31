package org.evoionosp.abstrak.data.audiobook.repository

import androidx.room.withTransaction
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.evoionosp.abstrak.data.audiobook.local.dao.BookProgressDao
import org.evoionosp.abstrak.data.audiobook.local.dao.PendingProgressDao
import org.evoionosp.abstrak.data.audiobook.local.entity.BookProgressEntity
import org.evoionosp.abstrak.data.audiobook.local.mapper.toDomain
import org.evoionosp.abstrak.data.audiobook.local.mapper.toEntity
import org.evoionosp.abstrak.data.library.local.db.AbstrakDatabase
import org.evoionosp.abstrak.data.library.remote.api.AudiobookshelfLibraryServiceFactory
import org.evoionosp.abstrak.data.library.remote.mapper.toBookProgressEntity
import org.evoionosp.abstrak.data.library.remote.mapper.toPlaybackProgress
import org.evoionosp.abstrak.data.library.remote.mapper.toUpdateRequest
import org.evoionosp.abstrak.data.network.HTTP_FORBIDDEN
import org.evoionosp.abstrak.data.network.HTTP_NOT_FOUND
import org.evoionosp.abstrak.data.network.HTTP_UNAUTHORIZED
import org.evoionosp.abstrak.data.network.ServerRequests
import org.evoionosp.abstrak.data.network.bearer
import org.evoionosp.abstrak.data.network.joinOrTry
import org.evoionosp.abstrak.data.session.withTransactionIfOwned
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.playback.ProgressMerge
import org.evoionosp.abstrak.domain.audiobook.repository.ProgressRepository
import org.evoionosp.abstrak.domain.connectivity.ConnectivityObserver
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.server.ServerReachability
import org.evoionosp.abstrak.domain.server.SingleFlight
import org.evoionosp.abstrak.domain.session.SessionOwnership
import org.evoionosp.abstrak.domain.time.WallClock
import retrofit2.HttpException
import timber.log.Timber

@Singleton
class ProgressRepositoryImpl
    @Inject
    constructor(
        private val database: AbstrakDatabase,
        private val bookProgressDao: BookProgressDao,
        private val pendingProgressDao: PendingProgressDao,
        private val serviceFactory: AudiobookshelfLibraryServiceFactory,
        connectivityObserver: ConnectivityObserver,
        @param:Named("io") private val ioDispatcher: CoroutineDispatcher,
        private val sessionOwnership: SessionOwnership,
        private val clock: WallClock,
        private val serverReachability: ServerReachability,
    ) : ProgressRepository {
        private val requests = ServerRequests(connectivityObserver, ioDispatcher)

        // one request at a time for each: a caller asking while one is on its way joins it
        private val readsOfEveryBook = SingleFlight<Pair<String, String>, DomainResult<Unit>>()
        private val readsOfBook = SingleFlight<Pair<String, String>, DomainResult<PlaybackProgress?>>()
        private val progressReads = AtomicLong()
        private val progressRecordLock = Mutex()
        private val progressReadFences = ProgressReadFences()

        /** When the server last took a save of each book: a read of its records sent before can't drop the book's. */
        private val sentAtMillis = ConcurrentHashMap<String, Long>()

        override fun observeContinueListening(libraryId: String): Flow<List<Audiobook>> =
            bookProgressDao.observeContinueListening(libraryId, CONTINUE_LISTENING_LIMIT).map { shelf ->
                shelf.map { it.audiobook.toDomain().copy(progressSeconds = it.currentTimeSeconds) }
            }

        override fun observeProgress(audiobookId: String): Flow<PlaybackProgress?> =
            bookProgressDao.observe(audiobookId).map { it?.toDomain() }.distinctUntilChanged()

        override fun observeStartedBooks(): Flow<Set<String>> =
            bookProgressDao.observeStarted().map { it.toSet() }.distinctUntilChanged()

        override fun observeFinishedBooks(): Flow<Set<String>> =
            bookProgressDao.observeFinished().map { it.toSet() }.distinctUntilChanged()

        override suspend fun refreshProgress(
            baseUrl: String,
            accessToken: String,
        ): DomainResult<Unit> =
            readsOfEveryBook.joinOrTry(serverReachability, baseUrl to accessToken) {
                requests.run("Reading the progress of every book") {
                    reading {
                        askedAtMillis,
                        readOrder,
                        ->
                        readEveryBook(baseUrl, accessToken, askedAtMillis, readOrder)
                    }
                }
            }

        private suspend fun readEveryBook(
            baseUrl: String,
            accessToken: String,
            askedAtMillis: Long,
            readOrder: Long,
        ): DomainResult<Unit> {
            val records =
                serviceFactory
                    .create(baseUrl)
                    .meProgress(authorization = bearer(accessToken))
                    .mediaProgress
                    .orEmpty()
                    .mapNotNull { it.toBookProgressEntity() }
            val kept =
                committingProgressRecord {
                    database
                        .withTransactionIfOwned(sessionOwnership, accessToken) {
                            keepServerRecords(records, askedAtMillis, readOrder)
                        }?.also { progressReadFences.bulkAbsence(it.present, readOrder) }
                }
            if (kept != null) {
                Timber.i(
                    "Progress read from the server: %d books, %d newer than the device's, %d gone from the server",
                    records.size,
                    kept.taken,
                    kept.dropped,
                )
            }
            return DomainResult.Success(Unit)
        }

        override suspend fun fetchProgress(
            baseUrl: String,
            accessToken: String,
            audiobookId: String,
        ): DomainResult<PlaybackProgress?> =
            readsOfBook.joinOrTry(serverReachability, audiobookId to accessToken) {
                requests.run("Reading the progress of $audiobookId") {
                    reading { askedAtMillis, readOrder ->
                        readBook(baseUrl, accessToken, audiobookId, askedAtMillis, readOrder)
                    }
                }
            }

        private suspend fun readBook(
            baseUrl: String,
            accessToken: String,
            audiobookId: String,
            askedAtMillis: Long,
            readOrder: Long,
        ): DomainResult<PlaybackProgress?> {
            val answer =
                try {
                    serviceFactory.create(baseUrl).mediaProgress(
                        authorization = bearer(accessToken),
                        itemId = audiobookId,
                    )
                } catch (exception: HttpException) {
                    // no progress to read: none yet, the book is gone, or it's no longer the user's
                    if (exception.code() != HTTP_FORBIDDEN && exception.code() != HTTP_NOT_FOUND) throw exception
                    Timber.d("No progress for %s on the server (HTTP %d)", audiobookId, exception.code())
                    null
                }
            val progress = answer?.toPlaybackProgress()
            val record =
                progress
                    ?.toEntity(audiobookId, answer.progress)
                    ?.copy(hiddenFromContinueListening = answer.hideFromContinueListening == true)
            return when (val kept = keepServerRecord(accessToken, audiobookId, record, askedAtMillis, readOrder)) {
                is DomainResult.Success -> DomainResult.Success(progress)
                is DomainResult.Failure -> kept
            }
        }

        /** Runs [read] with when it was asked, a save the device makes from then on being newer, and its order. */
        private suspend fun <T> reading(read: suspend (askedAtMillis: Long, readOrder: Long) -> T): T {
            val askedAtMillis = clock.nowMillis()
            val readOrder = startProgressRead()
            return try {
                read(askedAtMillis, readOrder)
            } finally {
                finishProgressRead(readOrder)
            }
        }

        private class KeptRecords(
            val taken: Int,
            val dropped: Int,
            val present: Set<String>,
        )

        /**
         * Takes the server's record of each book where it's newer than the device's (a tie is the server's), and drops
         * the device's record of a book the server has none of, unless the answer can't know of it ([outlives]).
         */
        private suspend fun keepServerRecords(
            server: List<BookProgressEntity>,
            askedAtMillis: Long,
            readOrder: Long,
        ): KeptRecords {
            val newest =
                server.groupBy { it.audiobookId }.mapValues { (_, records) ->
                    records.maxBy { it.lastUpdateMillis }
                }
            val onDevice = bookProgressDao.getAll().associateBy { it.audiobookId }
            val eligible = newest.filterKeys { !absentAfter(it, readOrder) }
            val taken = eligible.values.filter { takesOver(onDevice[it.audiobookId], it) }
            val queued = pendingProgressDao.getAll().mapTo(HashSet()) { it.audiobookId }
            val dropped =
                onDevice.values
                    .filter {
                        !absentAfter(it.audiobookId, readOrder) &&
                            it.audiobookId !in newest && !it.outlives(askedAtMillis, it.audiobookId in queued)
                    }.map { it.audiobookId }
            if (taken.isNotEmpty()) bookProgressDao.upsertAll(taken)
            dropped.chunked(DELETE_BATCH).forEach { bookProgressDao.deleteAll(it) }
            return KeptRecords(taken.size, dropped.size, newest.keys)
        }

        /** A committed record and its ordering marker stay together, even if the caller stops waiting. */
        private suspend fun <T> committingProgressRecord(block: suspend () -> T): T =
            progressRecordLock.withLock { withContext(NonCancellable) { block() } }

        private suspend fun startProgressRead(): Long =
            progressRecordLock.withLock {
                progressReads.incrementAndGet().also { progressReadFences.started(it) }
            }

        private suspend fun finishProgressRead(readOrder: Long) {
            withContext(NonCancellable) {
                progressRecordLock.withLock { progressReadFences.finished(readOrder) }
            }
        }

        private fun absentAfter(
            audiobookId: String,
            readOrder: Long,
        ): Boolean = progressReadFences.rejects(audiobookId, readOrder)

        /**
         * Whether the device's record stays though an answer to a request sent at [askedAtMillis] has none: a save of the
         * book is queued, the server took one after that, or the record is newer than the request.
         */
        private fun BookProgressEntity.outlives(
            askedAtMillis: Long,
            isQueued: Boolean,
        ): Boolean =
            isQueued || (sentAtMillis[audiobookId] ?: Long.MIN_VALUE) >= askedAtMillis ||
                lastUpdateMillis >= askedAtMillis

        /** As [keepServerRecords] does for every book, with the server's [record] of one, or the server having none. */
        private suspend fun keepServerRecord(
            accessToken: String,
            audiobookId: String,
            record: BookProgressEntity?,
            askedAtMillis: Long,
            readOrder: Long,
        ): DomainResult<Unit> =
            try {
                committingProgressRecord {
                    val committed =
                        database.withTransactionIfOwned(sessionOwnership, accessToken) {
                            if (absentAfter(audiobookId, readOrder)) {
                                return@withTransactionIfOwned DomainResult.Failure(CatalogError.SUPERSEDED)
                            }
                            val onDevice = bookProgressDao.get(audiobookId)
                            val queued = pendingProgressDao.get(audiobookId)
                            // The queued save itself still needs sending; a record newer than it supersedes this reply.
                            if (record != null && onDevice != null &&
                                onDevice.lastUpdateMillis > record.lastUpdateMillis &&
                                (queued == null || onDevice.lastUpdateMillis > queued.savedAtMillis)
                            ) {
                                return@withTransactionIfOwned DomainResult.Failure(CatalogError.SUPERSEDED)
                            }
                            val removed =
                                record == null && onDevice != null &&
                                    !onDevice.outlives(askedAtMillis, queued != null)
                            if (record != null) {
                                if (takesOver(onDevice, record)) bookProgressDao.upsert(record)
                            } else if (removed) {
                                bookProgressDao.delete(audiobookId)
                            }
                            DomainResult.Success(Unit)
                        }
                    when (committed) {
                        is DomainResult.Success -> {
                            if (record == null) progressReadFences.absent(audiobookId, readOrder)
                            DomainResult.Success(Unit)
                        }

                        is DomainResult.Failure -> {
                            committed
                        }

                        null -> {
                            DomainResult.Failure(CatalogError.SUPERSEDED)
                        }
                    }
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                Timber.w(exception, "Keeping the server's progress of %s failed", audiobookId)
                DomainResult.Failure(CatalogError.UNKNOWN)
            }

        /** The server's [record] replaces the device's, unless the device's is the same or newer (ProgressMerge). */
        private fun takesOver(
            onDevice: BookProgressEntity?,
            record: BookProgressEntity,
        ): Boolean =
            onDevice == null ||
                (onDevice != record && !ProgressMerge.isDeviceNewer(onDevice.toDomain(), record.toDomain()))

        override suspend fun recordProgress(
            audiobookId: String,
            progress: PlaybackProgress,
        ) {
            withContext(ioDispatcher) {
                try {
                    database.withTransaction {
                        val saved = progress.toEntity(audiobookId)
                        // hidden from Continue Listening until the place moves, as the server keeps it
                        val hidden =
                            bookProgressDao.get(audiobookId)?.let {
                                it.hiddenFromContinueListening && it.currentTimeSeconds == saved.currentTimeSeconds
                            } == true
                        bookProgressDao.upsert(saved.copy(hiddenFromContinueListening = hidden))
                    }
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    Timber.w(exception, "Recording the progress of %s failed", audiobookId)
                }
            }
        }

        override suspend fun dropProgress(audiobookId: String) {
            withContext(ioDispatcher) {
                try {
                    committingProgressRecord {
                        database.withTransaction { bookProgressDao.delete(audiobookId) }
                        progressReadFences.absent(audiobookId, progressReads.incrementAndGet())
                    }
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    Timber.w(exception, "Dropping the progress of %s failed", audiobookId)
                }
            }
        }

        override suspend fun saveProgress(
            baseUrl: String,
            accessToken: String,
            audiobookId: String,
            progress: PlaybackProgress,
        ): DomainResult<Unit> =
            requests.run("Saving the progress of $audiobookId", ::saveErrorFor) {
                val response =
                    serviceFactory.create(baseUrl).updateMediaProgress(
                        authorization = bearer(accessToken),
                        itemId = audiobookId,
                        body = progress.toUpdateRequest(),
                    )
                if (!response.isSuccessful) throw HttpException(response)
                committingProgressRecord {
                    val isOwned = database.withTransactionIfOwned(sessionOwnership, accessToken) { true }
                    if (isOwned == true) sentAtMillis[audiobookId] = clock.nowMillis()
                }
                DomainResult.Success(Unit)
            }

        /** A 403 means the user may no longer have the book: like a 404, no retry changes it, so it isn't AUTH. */
        private fun saveErrorFor(status: Int): CatalogError =
            when (status) {
                HTTP_UNAUTHORIZED -> CatalogError.AUTH
                HTTP_FORBIDDEN, HTTP_NOT_FOUND -> CatalogError.NOT_FOUND
                else -> CatalogError.UNKNOWN
            }

        private companion object {
            /** As many books as the server's own list of books in progress gave Continue Listening. */
            const val CONTINUE_LISTENING_LIMIT = 50

            /** Keeps a delete's ids well under the 999 values older Android versions bind a statement. */
            const val DELETE_BATCH = 500
        }
    }
