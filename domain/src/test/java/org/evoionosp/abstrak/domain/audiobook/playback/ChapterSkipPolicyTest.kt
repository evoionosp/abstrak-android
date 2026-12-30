package org.evoionosp.abstrak.domain.audiobook.playback
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterSkipPolicyTest {
    private val chapters = listOf(chapter("One", 0), chapter("Two", 100), chapter("Three", 200))

    @Test
    fun `next goes to the first chapter after the place`() {
        assertEquals(200.0, ChapterSkipPolicy.nextChapterStart(150.0, chapters)!!, 0.0)
        assertEquals(100.0, ChapterSkipPolicy.nextChapterStart(0.0, chapters)!!, 0.0)
    }

    @Test
    fun `next goes nowhere from the last chapter, or without chapters`() {
        assertNull(ChapterSkipPolicy.nextChapterStart(250.0, chapters))
        assertNull(ChapterSkipPolicy.nextChapterStart(10.0, emptyList()))
    }

    @Test
    fun `previous well into a chapter restarts it`() {
        assertEquals(100.0, ChapterSkipPolicy.previousTarget(150.0, chapters), 0.0)
    }

    @Test
    fun `previous ten seconds into a chapter restarts it too`() {
        assertEquals(100.0, ChapterSkipPolicy.previousTarget(110.0, chapters), 0.0)
    }

    @Test
    fun `previous within a chapter's first three seconds goes to the chapter before`() {
        assertEquals(100.0, ChapterSkipPolicy.previousTarget(201.0, chapters), 0.0)
        assertEquals(0.0, ChapterSkipPolicy.previousTarget(100.0, chapters), 0.0)
        assertEquals(0.0, ChapterSkipPolicy.previousTarget(103.0, chapters), 0.0)
        assertEquals(100.0, ChapterSkipPolicy.previousTarget(103.5, chapters), 0.0)
    }

    @Test
    fun `previous in the first chapter restarts it, and without chapters goes to the book's start`() {
        assertEquals(0.0, ChapterSkipPolicy.previousTarget(1.0, chapters), 0.0)
        assertEquals(0.0, ChapterSkipPolicy.previousTarget(150.0, emptyList()), 0.0)
        assertEquals(0.0, ChapterSkipPolicy.previousTarget(2.0, listOf(chapter("One", 5), chapter("Two", 100))), 0.0)
    }

    @Test
    fun `a skip goes when no jump was asked for`() {
        assertTrue(ChapterSkipPolicy.mayJump(nowMs = 0L, last = null))
    }

    @Test
    fun `a skip is ignored while the last jump is on its way`() {
        val jump = ChapterJump(toSeconds = 100.0, askedAtMs = 1_000L)
        assertFalse(ChapterSkipPolicy.mayJump(nowMs = 1_000L, last = jump))
        assertFalse(ChapterSkipPolicy.mayJump(nowMs = 2_999L, last = jump))
    }

    @Test
    fun `a skip is ignored for half a second after the jump lands, and goes after that`() {
        val jump = ChapterJump(toSeconds = 100.0, askedAtMs = 1_000L, landedAtMs = 1_050L)
        assertFalse(ChapterSkipPolicy.mayJump(nowMs = 1_400L, last = jump))
        assertFalse(ChapterSkipPolicy.mayJump(nowMs = 1_549L, last = jump))
        assertTrue(ChapterSkipPolicy.mayJump(nowMs = 1_550L, last = jump))
    }

    @Test
    fun `a jump the player never confirms holds skips back for two seconds at most`() {
        val jump = ChapterJump(toSeconds = 100.0, askedAtMs = 1_000L)
        assertTrue(ChapterSkipPolicy.mayJump(nowMs = 3_000L, last = jump))
    }

    private fun chapter(
        title: String,
        start: Long,
    ) = AudiobookChapter(title = title, startInSeconds = start, endInSeconds = null)
}
