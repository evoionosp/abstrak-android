package org.evoionosp.abstrak.domain.bookmark

import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.bookmark.model.BookmarkTitles
import org.junit.Assert.assertEquals
import org.junit.Test

class BookmarkTitlesTest {
    private val chapters =
        listOf(
            AudiobookChapter(title = "Opening Credits", startInSeconds = 0, endInSeconds = 30),
            AudiobookChapter(title = "Chapter 1", startInSeconds = 30, endInSeconds = 4_000),
            AudiobookChapter(title = "  ", startInSeconds = 4_000, endInSeconds = 9_000),
        )

    @Test
    fun `a bookmark is titled after its chapter and how far into it`() {
        assertEquals("Chapter 1 · 4:12", BookmarkTitles.default(30.0 + 252, chapters, "Dune"))
        assertEquals("Opening Credits · 0:00", BookmarkTitles.default(0.0, chapters, "Dune"))
    }

    @Test
    fun `an hour or more into a chapter shows the hours`() {
        assertEquals("Chapter 1 · 1:02:03", BookmarkTitles.default(30.0 + 3_723, chapters, "Dune"))
    }

    @Test
    fun `without chapters, before the first or in an untitled one, the book's title and time into the book stand in`() {
        assertEquals("Dune · 1:02:03", BookmarkTitles.default(3_723.0, emptyList(), "Dune"))
        assertEquals(
            "Dune · 0:05",
            BookmarkTitles.default(5.0, listOf(AudiobookChapter("Part One", startInSeconds = 10, endInSeconds = 20)), "Dune"),
        )
        assertEquals("Dune · 1:10:00", BookmarkTitles.default(4_200.0, chapters, "Dune"))
    }

    @Test
    fun `the clock counts whole seconds`() {
        assertEquals("0:59", BookmarkTitles.clock(59.9))
        assertEquals("10:00", BookmarkTitles.clock(600.0))
        assertEquals("0:00", BookmarkTitles.clock(-3.0))
    }
}
