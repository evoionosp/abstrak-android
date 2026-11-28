package org.evoionosp.abstrak.presentation.bookdetails
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookTrack
import org.evoionosp.abstrak.domain.download.DownloadScopeCalculator
import org.evoionosp.abstrak.domain.download.model.DownloadStatus
import org.evoionosp.abstrak.domain.download.model.TrackDownload
import org.evoionosp.abstrak.presentation.ui.download.ACTIVE_DOWNLOAD_STATUSES
import org.evoionosp.abstrak.presentation.ui.download.DownloadButtonStatus
import org.evoionosp.abstrak.presentation.ui.download.DownloadUiState
import org.evoionosp.abstrak.presentation.ui.download.combinedDownloadProgress

/**
 * The whole book's download button: downloaded once every track from the listener's chapter on is,
 * and downloading only while a download of all of them runs. Downloading single chapters shows on
 * their rows, never here.
 */
internal fun bookDownloadUiState(
    chapters: List<AudiobookChapter>,
    tracks: List<AudiobookTrack>,
    downloads: List<TrackDownload>,
    positionSeconds: Double,
    isFinished: Boolean,
    calculator: DownloadScopeCalculator,
): DownloadUiState {
    val scope =
        calculator.bookTrackIndexes(
            chapters = chapters,
            tracks = tracks,
            positionSeconds = positionSeconds,
            isFinished = isFinished,
        )
    if (scope.isEmpty()) return DownloadUiState()
    val rows = downloads.filter { it.trackIndex in scope }
    val completed = rows.filter { it.status == DownloadStatus.COMPLETED }.map { it.trackIndex }.toSet()
    // A book download asks for every track in its scope at once; a chapter download asks for only some,
    // and must not make the whole book look like it's downloading.
    val requested = rows.filter { it.status != DownloadStatus.REMOVING }.map { it.trackIndex }.toSet()
    return when {
        completed.containsAll(scope) -> {
            DownloadUiState(
                status = DownloadButtonStatus.DOWNLOADED,
                downloadedBytes = rows.sumOf { it.bytesDownloaded },
            )
        }

        requested.containsAll(scope) && rows.any { it.status in ACTIVE_DOWNLOAD_STATUSES } -> {
            DownloadUiState(
                status = DownloadButtonStatus.DOWNLOADING,
                progressFraction = combinedDownloadProgress(rows),
                downloadedBytes = rows.sumOf { it.bytesDownloaded },
            )
        }

        else -> {
            DownloadUiState(downloadedBytes = rows.sumOf { it.bytesDownloaded })
        }
    }
}
