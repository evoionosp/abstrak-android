package org.evoionosp.abstrak.domain.download.repository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import org.evoionosp.abstrak.domain.download.model.BookDownloadSummary
import org.evoionosp.abstrak.domain.download.model.DownloadStatus
import org.evoionosp.abstrak.domain.download.model.DownloadedBook
import org.evoionosp.abstrak.domain.download.model.StorageUsage
import org.evoionosp.abstrak.domain.download.model.TrackDownload

interface DownloadRepository {
    fun observeTrackDownloads(audiobookId: String): Flow<List<TrackDownload>>

    /**
     * The book's tracks that play from the device: downloaded, still there and readable, and still
     * the version the server has. Downloading the book or a chapter fetches the rest again.
     */
    suspend fun usableTrackIndexes(audiobookId: String): Set<Int> =
        observeTrackDownloads(audiobookId)
            .first()
            .filter { it.status == DownloadStatus.COMPLETED }
            .map { it.trackIndex }
            .toSet()

    fun observeBookSummary(audiobookId: String): Flow<BookDownloadSummary?>

    fun observeDownloadedBooks(): Flow<List<DownloadedBook>>

    fun observeStorageUsage(): Flow<StorageUsage>

    suspend fun enqueueTracks(
        audiobookId: String,
        trackIndexes: List<Int>,
        wifiOnly: Boolean = false,
    )

    suspend fun cancelBook(audiobookId: String)

    suspend fun cancelTracks(
        audiobookId: String,
        trackIndexes: List<Int>,
    )

    suspend fun retryBook(audiobookId: String)

    suspend fun reconcileStorage()

    /** Stops downloads in progress and holds back queued ones, all staying queued, until [resumeDownloads]. */
    suspend fun pauseDownloads()

    /** Starts every queued download again, including any [pauseDownloads] held back. */
    suspend fun resumeDownloads()

    suspend fun deleteBook(audiobookId: String)

    suspend fun deleteTrack(
        audiobookId: String,
        trackIndex: Int,
    )

    suspend fun deleteAll()

    suspend fun localFileForTrack(
        audiobookId: String,
        trackIndex: Int,
    ): String?
}
