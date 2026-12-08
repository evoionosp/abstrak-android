package org.evoionosp.abstrak.playback
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookTrack
import org.evoionosp.abstrak.domain.audiobook.playback.PlaybackPositionCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterNavigatorTest {
    private var nowMs = 10_000L
    private val navigator = ChapterNavigator(PlaybackPositionCalculator()) { nowMs }
    private val book =
        NavigableBook(
            audiobookId = "book-1",
            chapters = (0..5).map { AudiobookChapter("Chapter $it", it * 50L, null) },
            tracks = (0..2).map { AudiobookTrack(it, it * 100L, 100L, "Track $it", "https://example.com/$it.mp3", null) },
            totalSeconds = 300.0,
        )

    @Test
    fun `a second chapter skip before the first lands goes nowhere`() {
        navigator.use(book)
        assertEquals(50.0, navigator.nextChapter(10.0)!!, 0.0)
        nowMs += 300
        assertNull(navigator.nextChapter(50.0))
        assertNull(navigator.previousChapter(50.0))
    }

    @Test
    fun `after the jump lands, a skip waits half a second`() {
        navigator.use(book)
        navigator.nextChapter(10.0)
        nowMs += 100
        navigator.landed(50.0)
        nowMs += 499
        assertNull(navigator.nextChapter(50.0))
        nowMs += 1
        assertEquals(100.0, navigator.nextChapter(50.0)!!, 0.0)
    }

    @Test
    fun `a jump that never lands holds skips back for two seconds`() {
        navigator.use(book)
        navigator.nextChapter(10.0)
        nowMs += 1_999
        assertNull(navigator.nextChapter(10.0))
        nowMs += 1
        assertEquals(50.0, navigator.nextChapter(10.0)!!, 0.0)
    }

    @Test
    fun `a seek landing where a skip went a moment ago is that skip's, though it already landed`() {
        navigator.use(book)
        val to = navigator.skip(40.0, -15.0)
        // SessionPlayer says its skip landed as it seeks, before the controller hears of the seek
        navigator.landed(to)
        nowMs += 100
        assertTrue(navigator.isSkipLanding(25.0))
    }

    @Test
    fun `a landing elsewhere, long after the skip, or after a chapter jump isn't a skip's`() {
        navigator.use(book)
        navigator.skip(40.0, -15.0)
        assertFalse(navigator.isSkipLanding(120.0))
        nowMs += 2_000
        assertFalse(navigator.isSkipLanding(25.0))
        navigator.use(book.copy(audiobookId = "book-2"))
        navigator.nextChapter(10.0)
        assertFalse(navigator.isSkipLanding(50.0))
    }

    @Test
    fun `a landing somewhere else doesn't settle the jump`() {
        navigator.use(book)
        navigator.nextChapter(10.0)
        navigator.landed(200.0)
        nowMs += 600
        assertNull(navigator.nextChapter(50.0))
    }

    @Test
    fun `seek skips add up from where the last one is going, until it lands`() {
        navigator.use(book)
        assertEquals(125.0, navigator.skip(95.0, 30.0), 0.0)
        assertEquals(155.0, navigator.skip(95.0, 30.0), 0.0)
        navigator.landed(125.0)
        assertEquals(185.0, navigator.skip(95.0, 30.0), 0.0)
        navigator.landed(185.0)
        assertEquals(60.0, navigator.skip(90.0, -30.0), 0.0)
    }

    @Test
    fun `a seek skip stays within the book`() {
        navigator.use(book)
        assertEquals(300.0, navigator.skip(290.0, 30.0), 0.0)
        navigator.landed(300.0)
        assertEquals(0.0, navigator.skip(5.0, -15.0), 0.0)
    }

    @Test
    fun `a chapter skip goes from where a seek skip is going`() {
        navigator.use(book)
        navigator.skip(40.0, 30.0)
        assertEquals(100.0, navigator.nextChapter(40.0)!!, 0.0)
    }

    @Test
    fun `book seconds map to and from the book's audio files`() {
        navigator.use(book)
        assertEquals(125.0, navigator.bookSeconds(1, 25_000L)!!, 0.0)
        val at = navigator.trackPosition(250.0)!!
        assertEquals(2, at.trackIndex)
        assertEquals(50_000L, at.offsetMs)
    }

    @Test
    fun `another book starts over, and with no book nothing moves`() {
        navigator.use(book)
        navigator.nextChapter(10.0)
        navigator.use(book.copy(audiobookId = "book-2"))
        assertEquals(50.0, navigator.nextChapter(10.0)!!, 0.0)
        navigator.clear()
        assertNull(navigator.nextChapter(10.0))
        assertNull(navigator.previousChapter(10.0))
        assertNull(navigator.bookSeconds(1, 0L))
        assertNull(navigator.trackPosition(10.0))
    }

    @Test
    fun `the same book again keeps a jump settling`() {
        navigator.use(book)
        navigator.nextChapter(10.0)
        navigator.use(book.copy(tracks = book.tracks.reversed()))
        assertNull(navigator.nextChapter(10.0))
    }

    @Test
    fun `whether there are chapters to go by follows the book`() {
        assertFalse(navigator.hasChapters.value)
        navigator.use(book)
        assertTrue(navigator.hasChapters.value)
        navigator.use(book.copy(audiobookId = "book-2", chapters = emptyList()))
        assertFalse(navigator.hasChapters.value)
        navigator.use(book)
        navigator.clear()
        assertFalse(navigator.hasChapters.value)
    }
}
