package org.evoionosp.abstrak.domain.audiobook.playback
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress

/**
 * Most recently updated wins, by [PlaybackProgress.lastUpdateMillis] on both sides.
 * Each record carries its writer's clock, so skew only decides updates made within the skew of each other.
 */
object ProgressMerge {
    /** The device wins only when strictly newer: a tie, or an undated device record, keeps the server's. */
    fun newest(
        device: PlaybackProgress?,
        server: PlaybackProgress?,
    ): PlaybackProgress? = if (device != null && isDeviceNewer(device, server)) device else server

    fun isDeviceNewer(
        device: PlaybackProgress,
        server: PlaybackProgress?,
    ): Boolean = server == null || device.lastUpdateMillis > server.lastUpdateMillis
}
