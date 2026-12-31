package org.evoionosp.abstrak.domain.audiobook.model

data class Audiobook(
    val id: String,
    val libraryId: String,
    /** Null when the server has none, as the [author]; `ShownNames` has what to show instead. */
    val title: String?,
    val author: String?,
    val coverUrl: String,
    val series: String?,
    val durationInSeconds: Long?,
    val progressSeconds: Double? = null,
    val hasAudio: Boolean = true,
    /** When the server last changed the book (epoch ms, the server's clock), as the catalog has it; null if unknown. */
    val updatedAtMillis: Long? = null,
    /** When the book was added to the server's library (epoch ms, the server's clock); null if unknown. */
    val addedAtMillis: Long? = null,
)
