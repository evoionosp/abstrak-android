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

    fun observeContinueListening(libraryId: String): Flow<List<Audiobook>>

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

    suspend fun refreshContinueListening(
        baseUrl: String,
        accessToken: String,
        libraryId: String,
    ): DomainResult<Unit>

    suspend fun fetchProgress(
        baseUrl: String,
        accessToken: String,
        audiobookId: String,
    ): DomainResult<PlaybackProgress?>

    suspend fun recordListeningProgress(
        libraryId: String,
        audiobookId: String,
        positionSeconds: Double,
        isFinished: Boolean,
    )

    /**
     * Takes a book off the local Continue Listening shelf: the server turned down its progress for
     * good (the book is gone, or the user may no longer have it), so its shelf won't list it either.
     */
    suspend fun dropFromContinueListening(audiobookId: String)

    suspend fun saveProgress(
        baseUrl: String,
        accessToken: String,
        audiobookId: String,
        progress: PlaybackProgress,
    ): DomainResult<Unit>
}
