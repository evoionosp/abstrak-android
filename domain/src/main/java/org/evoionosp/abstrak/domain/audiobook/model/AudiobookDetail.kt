package org.evoionosp.abstrak.domain.audiobook.model

data class AudiobookDetail(
    val audiobook: Audiobook,
    /**
     * As the server keeps it: HTML for most books, else plain text with its line breaks (a server's
     * plain version, or a book cached before descriptions were kept as HTML).
     */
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
)
