package org.evoionosp.abstrak.domain.audiobook.model

data class AudiobookChapter(
    /** Null when the server has none; it's shown by its place in the book then (`ShownNames`). */
    val title: String?,
    val startInSeconds: Long,
    val endInSeconds: Long?,
)
