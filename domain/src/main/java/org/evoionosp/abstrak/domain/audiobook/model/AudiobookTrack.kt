package org.evoionosp.abstrak.domain.audiobook.model

data class AudiobookTrack(
    val index: Int,
    val startOffsetInSeconds: Long,
    val durationInSeconds: Long,
    /** Null when the server has none. */
    val title: String?,
    val remoteUrl: String,
    val mimeType: String?,
)
