package org.evoionosp.abstrak.domain.download.repository
import kotlinx.coroutines.flow.Flow
import org.evoionosp.abstrak.domain.download.model.DownloadedBook
import org.evoionosp.abstrak.domain.download.model.StorageUsage
import org.evoionosp.abstrak.domain.download.model.TrackDownload

interface DownloadRepository {
    fun observeTrackDownloads(audiobookId: String): Flow<List<TrackDownload>>

    /**
     * The book's tracks that play from the device: downloaded, still there and readable, and the server's version.
     * No default: a finished row alone doesn't say a track can play.
     */
    suspend fun usableTrackIndexes(audiobookId: String): Set<Int>

    fun observeDownloadedBooks(): Flow<List<DownloadedBook>>

    fun observeStorageUsage(): Flow<StorageUsage>

    suspend fun enqueueTracks(
        audiobookId: String,
        trackIndexes: List<Int>,
        wifiOnly: Boolean,
    )

    suspend fun cancelBook(audiobookId: String)

    suspend fun cancelTracks(
        audiobookId: String,
        trackIndexes: List<Int>,
    )

    suspend fun reconcileStorage()

    /** Stops downloads in progress and holds back queued ones, all staying queued, until [resumeDownloads]. */
    suspend fun pauseDownloads()

    /** Starts every queued download again, including any [pauseDownloads] held back. */
    suspend fun resumeDownloads()

    suspend fun deleteBook(audiobookId: String)

    /**
     * Deletes these tracks' downloads and resumes the book's others. With a [signInKey], the sign-in the delete was
     * asked under, nothing goes once another took over.
     */
    suspend fun deleteTracks(
        audiobookId: String,
        trackIndexes: List<Int>,
        signInKey: String? = null,
    )

    suspend fun deleteAll()

    suspend fun localFileForTrack(
        audiobookId: String,
        trackIndex: Int,
    ): String?
}
