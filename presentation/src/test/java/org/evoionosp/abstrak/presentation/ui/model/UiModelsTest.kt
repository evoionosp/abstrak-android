package org.evoionosp.abstrak.presentation.ui.model
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UiModelsTest {
    @Test
    fun `the minutes left are rounded to the nearest minute`() {
        assertEquals(330L, minutesLeft(durationInSeconds = 36_000L, progressSeconds = 16_200.0))
        assertEquals(45L, minutesLeft(durationInSeconds = 3_600L, progressSeconds = 900.0))
        assertEquals(119L, minutesLeft(durationInSeconds = 7_265L, progressSeconds = 120.5))
    }

    @Test
    fun `a book nearly done has a minute left, not none`() {
        assertEquals(1L, minutesLeft(durationInSeconds = 3_600L, progressSeconds = 3_580.0))
    }

    @Test
    fun `no minutes left without a length, a place, or time left`() {
        assertNull(minutesLeft(durationInSeconds = null, progressSeconds = 120.0))
        assertNull(minutesLeft(durationInSeconds = 3_600L, progressSeconds = null))
        assertNull(minutesLeft(durationInSeconds = 3_600L, progressSeconds = 3_600.0))
        assertNull(minutesLeft(durationInSeconds = 3_600L, progressSeconds = 9_999.0))
    }

    @Test
    fun `toUiModel carries the minutes left when progress is known`() {
        assertEquals(330L, audiobook(progressSeconds = 16_200.0).toUiModel().minutesLeft)
    }

    @Test
    fun `toUiModel leaves the minutes left null without progress`() {
        assertNull(audiobook(progressSeconds = null).toUiModel().minutesLeft)
    }

    @Test
    fun `a book without audio stays one through the ui model and back`() {
        val ebook = audiobook(progressSeconds = null).copy(hasAudio = false)
        assertFalse(ebook.toUiModel().hasAudio)
        assertFalse(ebook.toUiModel().toDomain().hasAudio)
        assertTrue(audiobook(progressSeconds = null).toUiModel().toDomain().hasAudio)
    }

    @Test
    fun `a book's authors are credited one by one, as the catalog joins them`() {
        assertEquals(listOf("Terry Pratchett", "Neil Gaiman"), audiobook(author = "Terry Pratchett, Neil Gaiman").authorNames())
        assertEquals(listOf("Aesop"), audiobook(author = " Aesop ,, ").authorNames())
    }

    @Test
    fun `a book the server names no author for credits none, and stays without one through the ui model and back`() {
        val anonymous = audiobook(author = null).copy(title = null)
        assertEquals(emptyList<String>(), anonymous.authorNames())
        assertEquals(emptyList<String>(), anonymous.toUiModel().authorNames)
        assertEquals(null to null, anonymous.toUiModel().let { it.title to it.author })
        assertEquals(anonymous, anonymous.toUiModel().toDomain())
    }

    private fun audiobook(
        progressSeconds: Double? = null,
        author: String? = "Frank Herbert",
    ) = Audiobook(
        id = "book-1",
        libraryId = "lib-1",
        title = "Dune",
        author = author,
        coverUrl = "https://example.com/cover.jpg",
        series = null,
        durationInSeconds = 36_000L,
        progressSeconds = progressSeconds,
    )
}
