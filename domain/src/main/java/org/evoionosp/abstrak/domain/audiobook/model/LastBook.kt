package org.evoionosp.abstrak.domain.audiobook.model

/**
 * The book the player last had, for the account it played under, and where this device last had it: what comes back
 * after the app's process ends, for that account only, as the rest of its data on the device.
 */
data class LastBook(
    val accountKey: String,
    val libraryId: String,
    val audiobookId: String,
    val place: PlaybackProgress,
)
