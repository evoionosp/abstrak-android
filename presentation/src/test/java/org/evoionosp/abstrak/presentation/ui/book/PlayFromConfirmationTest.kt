package org.evoionosp.abstrak.presentation.ui.book

import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.bookmark.model.Bookmark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayFromConfirmationTest {
    private val gone = mutableListOf<PlayFrom>()
    private val confirmation = PlayFromConfirmation()
    private val chapter = PlayFrom.Chapter("book", AudiobookChapter("The Two Frogs", 513, 575))
    private val bookmark = PlayFrom.AtBookmark(Bookmark("book", 790.5, "Mice bell idea", 1L))

    @Test
    fun `a listener with a place to lose is asked first, and goes once they say yes`() {
        confirmation.request(chapter, placeSeconds = 12.0) { gone += it }
        assertEquals(chapter, confirmation.target.value)
        assertEquals(emptyList<PlayFrom>(), gone)
        confirmation.confirm { gone += it }
        assertEquals(listOf<PlayFrom>(chapter), gone)
        assertNull(confirmation.target.value)
    }

    @Test
    fun `saying no goes nowhere`() {
        confirmation.request(bookmark, placeSeconds = 12.0) { gone += it }
        confirmation.dismiss()
        confirmation.confirm { gone += it }
        assertNull(confirmation.target.value)
        assertEquals(emptyList<PlayFrom>(), gone)
    }

    @Test
    fun `at the very start there's nothing to lose, so it goes straight there`() {
        confirmation.request(bookmark, placeSeconds = 0.0) { gone += it }
        assertNull(confirmation.target.value)
        assertEquals(listOf<PlayFrom>(bookmark), gone)
    }

    @Test
    fun `a chapter plays from its start, a bookmark from its second`() {
        assertEquals("The Two Frogs" to 513.0, chapter.title to chapter.seconds)
        assertEquals("Mice bell idea" to 790.5, bookmark.title to bookmark.seconds)
    }
}
