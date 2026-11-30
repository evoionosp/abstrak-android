package org.evoionosp.abstrak.domain.audiobook.model

/**
 * A save the server couldn't take yet, one per book. Its [PlaybackProgress.lastUpdateMillis] identifies the row
 * and is what merges compare against the server's.
 */
data class PendingProgress(
    val libraryId: String,
    val audiobookId: String,
    val progress: PlaybackProgress,
)
