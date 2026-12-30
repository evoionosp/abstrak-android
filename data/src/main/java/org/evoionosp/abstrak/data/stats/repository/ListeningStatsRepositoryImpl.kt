package org.evoionosp.abstrak.data.stats.repository
import java.io.IOException
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.evoionosp.abstrak.data.audiobook.local.dao.AudiobookDao
import org.evoionosp.abstrak.data.audiobook.local.dao.BookProgressDao
import org.evoionosp.abstrak.data.diagnostics.causeClasses
import org.evoionosp.abstrak.data.library.remote.api.AudiobookshelfLibraryServiceFactory
import org.evoionosp.abstrak.data.network.toCatalogError
import org.evoionosp.abstrak.data.stats.local.ListeningSessionDao
import org.evoionosp.abstrak.data.stats.local.ListeningStatsStore
import org.evoionosp.abstrak.data.stats.local.toDomain
import org.evoionosp.abstrak.data.stats.remote.dto.ListeningSessionsRequestDto
import org.evoionosp.abstrak.data.stats.remote.mapper.ListeningDevice
import org.evoionosp.abstrak.data.stats.remote.mapper.secondsByDay
import org.evoionosp.abstrak.data.stats.remote.mapper.toDto
import org.evoionosp.abstrak.data.stats.remote.mapper.toStoredListening
import org.evoionosp.abstrak.domain.connectivity.ConnectivityObserver
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.server.SingleFlight
import org.evoionosp.abstrak.domain.session.AccountDataLock
import org.evoionosp.abstrak.domain.session.SessionOwnership
import org.evoionosp.abstrak.domain.stats.model.ListeningHistory
import org.evoionosp.abstrak.domain.stats.model.ListeningSession
import org.evoionosp.abstrak.domain.stats.repository.ListeningStatsRepository
import org.evoionosp.abstrak.domain.time.WallClock
import retrofit2.HttpException
import timber.log.Timber

@Singleton
class ListeningStatsRepositoryImpl
    @Inject
    constructor(
        private val store: ListeningStatsStore,
        private val bookProgressDao: BookProgressDao,
        private val sessionDao: ListeningSessionDao,
        private val audiobookDao: AudiobookDao,
        private val device: ListeningDevice,
        private val serviceFactory: AudiobookshelfLibraryServiceFactory,
        private val connectivityObserver: ConnectivityObserver,
        private val sessionOwnership: SessionOwnership,
        private val accountDataLock: AccountDataLock,
        private val clock: WallClock,
        @param:Named("io") private val ioDispatcher: CoroutineDispatcher,
    ) : ListeningStatsRepository {
        private val requests = SingleFlight<Pair<String, String>, DomainResult<Unit>>()

        /** One at a time: an answer from while sessions are on their way could count them or not. */
        private val exchange = Mutex()

        /** The books finished are the device's own records of them, which are newer than the server's answer. */
        override fun observeHistory(): Flow<ListeningHistory?> =
            combine(
                store.listening,
                sessionDao.observeAll(),
                bookProgressDao.observeFinished(),
            ) { listening, unsent, finished ->
                listening?.plus(unsent.map { it.toDomain() }.secondsByDay())?.run {
                    ListeningHistory(
                        itemsFinished = finished.size,
                        daysListened,
                        totalSeconds,
                        secondsByDay,
                        readAtMillis,
                    )
                }
            }

        override suspend fun refreshHistory(
            baseUrl: String,
            accessToken: String,
        ): DomainResult<Unit> =
            requests.run(baseUrl to accessToken) {
                exchanging("Reading the listening stats") {
                    val listening =
                        serviceFactory
                            .create(baseUrl)
                            .listeningStats(authorization = "Bearer $accessToken")
                            .toStoredListening(readAtMillis = clock.nowMillis())
                    accountDataLock.withLock {
                        // an answer that comes after a sign-out or another sign-in is dropped
                        if (sessionOwnership.isCurrent(accessToken)) store.put(listening)
                    }
                    Timber.i("Listening stats read from the server: %d days listened", listening.daysListened)
                }
            }

        override suspend fun sendSessions(
            baseUrl: String,
            accessToken: String,
            sessions: List<ListeningSession>,
        ): DomainResult<Unit> =
            exchanging("Sending the time listened") {
                val books = audiobookDao.getAudiobooks(sessions.map { it.audiobookId }.toSet()).associateBy { it.id }
                val answer =
                    serviceFactory.create(baseUrl).sendListeningSessions(
                        authorization = "Bearer $accessToken",
                        body =
                            ListeningSessionsRequestDto(
                                deviceInfo = device.info(store.deviceId()),
                                sessions = sessions.map { it.toDto(books[it.audiobookId]) },
                            ),
                    )
                // one turned down is of a book that is gone, or no longer the user's: no retry can change that
                val turnedDown =
                    answer.results
                        .orEmpty()
                        .filter { it.success == false }
                        .mapNotNull { it.id }
                        .toSet()
                accountDataLock.withLock {
                    if (!sessionOwnership.isCurrent(accessToken)) return@withLock
                    sessionDao.delete(sessions.map { it.id })
                    store.add(sessions.filterNot { it.id in turnedDown }.secondsByDay())
                }
                Timber.i("Time listened sent: %d sessions, %d turned down", sessions.size, turnedDown.size)
            }

        /** Runs [request], alone, and says how it went; [what] names it in the log. */
        private suspend fun exchanging(
            what: String,
            request: suspend () -> Unit,
        ): DomainResult<Unit> {
            return withContext(ioDispatcher) {
                if (!connectivityObserver.isConnected()) {
                    return@withContext DomainResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE)
                }
                try {
                    exchange.withLock { request() }
                    DomainResult.Success(Unit)
                } catch (exception: HttpException) {
                    if (exception.code() == 401 || exception.code() == 403) {
                        Timber.d("%s failed with HTTP %d", what, exception.code())
                        DomainResult.Failure(CatalogError.AUTH)
                    } else {
                        Timber.w("%s failed with HTTP %d", what, exception.code())
                        DomainResult.Failure(CatalogError.UNKNOWN)
                    }
                } catch (exception: IOException) {
                    Timber.d("%s failed: no connection (%s)", what, exception.causeClasses())
                    DomainResult.Failure(exception.toCatalogError())
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    Timber.e(exception, "%s failed", what)
                    DomainResult.Failure(CatalogError.UNKNOWN)
                }
            }
        }
    }
