package org.evoionosp.abstrak.domain.bookmark.model

/** Audiobookshelf knows a bookmark by its book and [timeSeconds] into the whole book; no two share a second. */
data class Bookmark(
    val audiobookId: String,
    val timeSeconds: Double,
    val title: String,
    val createdAtMillis: Long,
)
