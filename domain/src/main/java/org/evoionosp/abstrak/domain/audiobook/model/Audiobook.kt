package org.evoionosp.abstrak.domain.audiobook.model

data class Audiobook(
    val id: String,
    val libraryId: String,
    val title: String,
    val author: String,
    val coverUrl: String,
    val series: String?,
    val durationInSeconds: Long?,
    val progressSeconds: Double? = null,
    val hasAudio: Boolean = true,
) {
    companion object {
        /** The [author] of a book the server names no author for. */
        const val UNKNOWN_AUTHOR = "Unknown Author"
    }
}
