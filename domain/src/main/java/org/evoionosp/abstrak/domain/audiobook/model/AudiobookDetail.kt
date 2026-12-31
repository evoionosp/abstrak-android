package org.evoionosp.abstrak.domain.audiobook.model

data class AudiobookDetail(
    val audiobook: Audiobook,
    /** HTML for most books, else plain text with its line breaks. */
    val description: String?,
    val chapters: List<AudiobookChapter>,
    val tracks: List<AudiobookTrack>,
    val refreshedAtMillis: Long,
    val subtitle: String? = null,
    val narrators: List<String> = emptyList(),
    /** The series' own name ("Aesop's Fables"), without the book's number in it. */
    val seriesName: String? = null,
    /** The book's number in its series, as the server writes it ("7", "2.5"). */
    val seriesSequence: String? = null,
    val genres: List<String> = emptyList(),
    val publishedYear: String? = null,
    val language: String? = null,
    /** What the book takes on the server, in bytes: its audio files, and its ebook file if it has one. */
    val sizeBytes: Long? = null,
    /** When the server last changed the book these details are of (epoch ms, the server's clock); null if unknown. */
    val updatedAtMillis: Long? = null,
) {
    /** The book's length as the server gives it, or as its tracks add up to; null when neither says. */
    val totalSeconds: Double?
        get() =
            audiobook.durationInSeconds?.takeIf { it > 0 }?.toDouble()
                ?: tracks
                    .lastOrNull()
                    ?.let { (it.startOffsetInSeconds + it.durationInSeconds).toDouble() }
                    ?.takeIf { it > 0 }

    /** Whether these are the details of the book as [catalogCopy] dates it, so the server has nothing newer. */
    fun isCurrentFor(catalogCopy: Audiobook?): Boolean =
        updatedAtMillis != null && updatedAtMillis == catalogCopy?.updatedAtMillis
}
