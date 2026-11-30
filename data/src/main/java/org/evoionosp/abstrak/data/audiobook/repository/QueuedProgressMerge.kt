package org.evoionosp.abstrak.data.audiobook.repository
import org.evoionosp.abstrak.data.audiobook.local.entity.ContinueListeningEntity
import org.evoionosp.abstrak.data.audiobook.local.entity.PendingProgressEntity

internal fun mergeQueuedProgress(
    shelf: List<ContinueListeningEntity>,
    queued: List<PendingProgressEntity>,
): List<ContinueListeningEntity> {
    val merged = shelf.associateByTo(LinkedHashMap()) { it.audiobookId }
    for (pending in queued) {
        val item = merged[pending.audiobookId]
        // The most recently updated record wins, as in ProgressMerge (a tie keeps the server's), even when
        // the shelf row has no position: a missing position only means fetching it failed.
        if (item != null && pending.savedAtMillis <= item.progressLastUpdateMillis) continue
        if (leavesContinueListening(pending.isFinished, pending.currentTimeSeconds)) {
            merged.remove(pending.audiobookId)
        } else {
            merged[pending.audiobookId] =
                ContinueListeningEntity(
                    audiobookId = pending.audiobookId,
                    libraryId = pending.libraryId,
                    progressLastUpdateMillis = maxOf(item?.progressLastUpdateMillis ?: 0L, pending.savedAtMillis),
                    currentTimeSeconds = pending.currentTimeSeconds,
                )
        }
    }
    return merged.values.toList()
}

/** Finished or back at the very start: the server's shelf drops both, and so does the device's. */
internal fun leavesContinueListening(
    isFinished: Boolean,
    positionSeconds: Double,
): Boolean = isFinished || positionSeconds <= 0.0
