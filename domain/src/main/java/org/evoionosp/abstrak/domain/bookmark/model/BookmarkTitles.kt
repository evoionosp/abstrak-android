package org.evoionosp.abstrak.domain.bookmark.model

import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter

/** The title a new bookmark gets until the listener renames it. */
object BookmarkTitles {
    private const val SEPARATOR = " · "

    /**
     * The chapter [timeSeconds] falls in and how far into it ("Chapter 3 · 4:12"); before the
     * first chapter, without chapters or for an untitled chapter, the book's title and the time
     * into the book ("Dune · 1:02:03").
     */
    fun default(
        timeSeconds: Double,
        chapters: List<AudiobookChapter>,
        bookTitle: String,
    ): String {
        val chapter = chapters.lastOrNull { it.startInSeconds <= timeSeconds }
        val chapterTitle = chapter?.title?.trim().orEmpty()
        return if (chapter != null && chapterTitle.isNotEmpty()) {
            chapterTitle + SEPARATOR + clock(timeSeconds - chapter.startInSeconds)
        } else {
            bookTitle.trim() + SEPARATOR + clock(timeSeconds)
        }
    }

    /** Whole seconds as m:ss, or h:mm:ss from an hour on. */
    fun clock(seconds: Double): String {
        val total = seconds.toLong().coerceAtLeast(0L)
        val hours = total / 3600
        val minutes = (total % 3600) / 60
        val secs = total % 60
        return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, secs) else "%d:%02d".format(minutes, secs)
    }
}
