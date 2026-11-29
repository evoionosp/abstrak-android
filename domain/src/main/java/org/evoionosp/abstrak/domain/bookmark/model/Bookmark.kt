package org.evoionosp.abstrak.domain.bookmark.model

/**
 * A place in a book the listener marked. Audiobookshelf keeps a user's bookmarks per book, each
 * known by the book and [timeSeconds], seconds into the whole book; no two share a second.
 */
data class Bookmark(
    val audiobookId: String,
    val timeSeconds: Double,
    val title: String,
    val createdAtMillis: Long,
)
