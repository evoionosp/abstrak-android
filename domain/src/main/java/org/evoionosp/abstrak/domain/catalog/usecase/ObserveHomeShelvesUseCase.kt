package org.evoionosp.abstrak.domain.catalog.usecase
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.repository.AudiobookRepository
import org.evoionosp.abstrak.domain.catalog.CatalogRefreshTracker
import org.evoionosp.abstrak.domain.catalog.CatalogRefreshes
import org.evoionosp.abstrak.domain.catalog.ShelfPicks
import org.evoionosp.abstrak.domain.catalog.model.HomeShelves
import org.evoionosp.abstrak.domain.catalog.model.ShelvesContent
import org.evoionosp.abstrak.domain.connectivity.ConnectivityObserver
import org.evoionosp.abstrak.domain.library.model.AudiobookLibrary
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.SyncStatus
import org.evoionosp.abstrak.domain.library.repository.LibraryRepository
import org.evoionosp.abstrak.domain.session.SessionStore
import org.evoionosp.abstrak.domain.time.WallClock

class ObserveHomeShelvesUseCase
    internal constructor(
        private val sessionStore: SessionStore,
        private val libraryRepository: LibraryRepository,
        private val audiobookRepository: AudiobookRepository,
        private val connectivityObserver: ConnectivityObserver,
        private val refreshTracker: CatalogRefreshTracker,
        private val clock: WallClock,
        private val zone: () -> ZoneId,
    ) {
        @Inject
        constructor(
            sessionStore: SessionStore,
            libraryRepository: LibraryRepository,
            audiobookRepository: AudiobookRepository,
            connectivityObserver: ConnectivityObserver,
            refreshTracker: CatalogRefreshTracker,
            clock: WallClock,
        ) : this(
            sessionStore,
            libraryRepository,
            audiobookRepository,
            connectivityObserver,
            refreshTracker,
            clock,
            ZoneId::systemDefault,
        )

        /**
         * Home's shelves for whoever is signed in, read from the device alone: never waiting for the network or a token
         * refresh. Null while no one is signed in; each sign-in reads them afresh.
         */
        @OptIn(ExperimentalCoroutinesApi::class)
        operator fun invoke(): Flow<HomeShelves?> =
            sessionStore.session
                .map { it?.signInKey }
                .distinctUntilChanged()
                .flatMapLatest { signInKey -> if (signInKey == null) flowOf(null) else shelvesFor(signInKey) }

        @OptIn(ExperimentalCoroutinesApi::class)
        private fun shelvesFor(signInKey: String): Flow<HomeShelves> =
            libraryRepository
                .observeLibraries()
                .distinctUntilChanged()
                .flatMapLatest { libraries ->
                    val library = libraries.firstOrNull { it.isSelected } ?: libraries.firstOrNull()
                    if (library == null) withoutLibrary(signInKey) else ofLibrary(signInKey, libraries, library)
                }

        @OptIn(ExperimentalCoroutinesApi::class)
        private fun ofLibrary(
            signInKey: String,
            libraries: List<AudiobookLibrary>,
            library: AudiobookLibrary,
        ): Flow<HomeShelves> =
            combine(
                audiobookRepository.observeAudiobooks(library.id),
                audiobookRepository.observeContinueListening(library.id),
                audiobookRepository.observeLibrarySyncStatus(library.id),
                connectivityObserver.observe(),
                audiobookRepository.observeStartedBooks(),
            ) { books, continueListening, syncStatus, canSync, started ->
                days().map { day ->
                    HomeShelves(
                        signInKey = signInKey,
                        libraries = libraries,
                        library = library,
                        syncStatus = syncStatus,
                        content =
                            libraryContent(
                                books = books,
                                continueListening = continueListening,
                                syncStatus = syncStatus,
                                canSync = canSync,
                                picks = ShelfPicks(library.id, day, started),
                            ),
                    )
                }
            }.flatMapLatest { it }

        private fun days(): Flow<LocalDate> =
            flow {
                while (true) {
                    val now = Instant.ofEpochMilli(clock.nowMillis())
                    val localZone = zone()
                    val today = now.atZone(localZone).toLocalDate()
                    val tomorrow = today.plusDays(1).atStartOfDay(localZone).toInstant()
                    emit(today)
                    delay(Duration.between(now, tomorrow).toMillis().coerceAtLeast(1L))
                }
            }.distinctUntilChanged()

        private fun withoutLibrary(signInKey: String): Flow<HomeShelves> =
            combine(refreshTracker.refreshes, connectivityObserver.observe()) { refreshes, canSync ->
                HomeShelves(
                    signInKey = signInKey,
                    libraries = emptyList(),
                    library = null,
                    syncStatus = if (refreshes.isRunning) SyncStatus.Syncing() else SyncStatus.Idle,
                    content = libraryListContent(refreshes, refreshes.lastFor(signInKey), canSync),
                )
            }
    }

/**
 * A library that has synced shows what it holds, empty or not. One that never has is loading while it syncs or can,
 * and otherwise unavailable, never empty.
 */
internal fun libraryContent(
    books: List<Audiobook>,
    continueListening: List<Audiobook>,
    syncStatus: SyncStatus,
    canSync: Boolean,
    picks: ShelfPicks,
): ShelvesContent =
    when {
        syncStatus.lastSyncedAtMillis != null -> {
            if (books.isEmpty()) {
                ShelvesContent.Empty
            } else {
                ShelvesContent.Books(books, continueListening, picks.recentlyAdded(books), picks.discover(books))
            }
        }

        syncStatus is SyncStatus.Syncing -> {
            ShelvesContent.Loading
        }

        !canSync -> {
            ShelvesContent.Unavailable(CatalogError.CONNECTIVITY_UNAVAILABLE)
        }

        else -> {
            syncStatus.failure()?.let(ShelvesContent::Unavailable) ?: ShelvesContent.Loading
        }
    }

/** With no library on the device: loading while the library list syncs or can, empty once the server said it has none. */
internal fun libraryListContent(
    refreshes: CatalogRefreshes,
    last: RefreshHomeCatalogResult?,
    canSync: Boolean,
): ShelvesContent {
    val error = (last as? RefreshHomeCatalogResult.Failure)?.error
    return when {
        refreshes.isRunning -> ShelvesContent.Loading
        error == CatalogError.NO_AUDIOBOOK_LIBRARIES -> ShelvesContent.Empty
        !canSync -> ShelvesContent.Unavailable(CatalogError.CONNECTIVITY_UNAVAILABLE)
        error != null && error != CatalogError.CONNECTIVITY_UNAVAILABLE -> ShelvesContent.Unavailable(error)
        else -> ShelvesContent.Loading
    }
}

/** Why the last sync failed, unless for being offline: back online, a sync runs again. */
private fun SyncStatus.failure(): CatalogError? =
    when (this) {
        is SyncStatus.Failed -> reason
        is SyncStatus.Stale -> reason
        else -> null
    }?.takeIf { it != CatalogError.CONNECTIVITY_UNAVAILABLE }
