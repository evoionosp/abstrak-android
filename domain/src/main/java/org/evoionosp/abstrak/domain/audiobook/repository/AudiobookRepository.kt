package org.evoionosp.abstrak.domain.audiobook.repository
import kotlinx.coroutines.flow.Flow
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookDetail
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.library.model.SyncStatus

interface AudiobookRepository {
    fun observeAudiobooks(libraryId: String): Flow<List<Audiobook>>

    fun observeAllAudiobooks(): Flow<List<Audiobook>>

    fun observeAudiobook(
        libraryId: String,
        audiobookId: String,
    ): Flow<Audiobook?>

    fun observeAudiobookDetail(
        libraryId: String,
        audiobookId: String,
    ): Flow<AudiobookDetail?>

    /** [libraryId]'s books in progress, the latest listened to first, from each book's record on the device. */
    fun observeContinueListening(libraryId: String): Flow<List<Audiobook>>

    /**
     * The device's record of where the user is in the book, dated, finished or not: this device's latest save, or the
     * server's record when that's newer. Null while the device knows of none.
     */
    fun observeProgress(audiobookId: String): Flow<PlaybackProgress?>

    /** The books the device's records say were started or finished, of any library. */
    fun observeStartedBooks(): Flow<Set<String>>

    /** Those of them that were finished. */
    fun observeFinishedBooks(): Flow<Set<String>>

    suspend fun refreshAudiobookDetail(
        baseUrl: String,
        accessToken: String,
        libraryId: String,
        audiobookId: String,
    ): DomainResult<Unit>

    fun observeLibrarySyncStatus(libraryId: String): Flow<SyncStatus>

    suspend fun refreshAudiobooks(
        baseUrl: String,
        accessToken: String,
        libraryId: String,
    ): DomainResult<Unit>

    /**
     * Reads the server's record of every book the user has started into the device's, keeping whichever of each is
     * newer; a book the server no longer has a record of loses the device's, unless a save of it is queued or newer.
     */
    suspend fun refreshProgress(
        baseUrl: String,
        accessToken: String,
    ): DomainResult<Unit>

    /**
     * The server's record, null when it has none; the device keeps the newer place.
     * A superseded or unapplied answer is a failure, never a place to act on or settle queued saves with.
     */
    suspend fun fetchProgress(
        baseUrl: String,
        accessToken: String,
        audiobookId: String,
    ): DomainResult<PlaybackProgress?>

    /** A save made on this device: it replaces the device's record of the book, whatever its date. */
    suspend fun recordProgress(
        audiobookId: String,
        progress: PlaybackProgress,
    )

    /** The server turned the book's progress down for good: the device keeps no record of it either. */
    suspend fun dropProgress(audiobookId: String)

    suspend fun saveProgress(
        baseUrl: String,
        accessToken: String,
        audiobookId: String,
        progress: PlaybackProgress,
    ): DomainResult<Unit>
}
