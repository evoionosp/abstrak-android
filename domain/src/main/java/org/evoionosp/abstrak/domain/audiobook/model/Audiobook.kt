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
    /** When the server last changed the book (epoch ms, the server's clock), as the catalog has it; null if unknown. */
    val updatedAtMillis: Long? = null,
    /** When the book was added to the server's library (epoch ms, the server's clock); null if unknown. */
    val addedAtMillis: Long? = null,
) {
    companion object {
        const val UNKNOWN_AUTHOR = "Unknown Author"
    }
}
