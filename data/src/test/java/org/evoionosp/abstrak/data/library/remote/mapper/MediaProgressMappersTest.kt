package org.evoionosp.abstrak.data.library.remote.mapper
import org.evoionosp.abstrak.data.audiobook.local.entity.BookProgressEntity
import org.evoionosp.abstrak.data.library.remote.dto.MediaProgressDto
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaProgressMappersTest {
    @Test
    fun `a book's record keeps its place, length, fraction, finish and date`() {
        val record =
            MediaProgressDto(
                libraryItemId = "dune",
                mediaItemType = "book",
                currentTime = 7_150.0,
                duration = 7_200.0,
                progress = 1.0,
                isFinished = true,
                lastUpdate = 2_000L,
                finishedAt = 1_900L,
            )
        assertEquals(BookProgressEntity("dune", 7_150.0, 7_200.0, 1.0, true, 1_900L, 2_000L), record.toBookProgressEntity())
        assertEquals(
            PlaybackProgress(7_150.0, 7_200.0, isFinished = true, lastUpdateMillis = 2_000L, finishedAtMillis = 1_900L),
            record.toPlaybackProgress(),
        )
    }

    @Test
    fun `a record without a fraction or a length works one out, and an unfinished one has no finish time`() {
        assertEquals(
            BookProgressEntity("dune", 1_800.0, 7_200.0, 0.25, false, null, 0L),
            MediaProgressDto(libraryItemId = "dune", currentTime = 1_800.0, duration = 7_200.0, finishedAt = 5L).toBookProgressEntity(),
        )
        assertEquals(
            BookProgressEntity("dune", 0.0, null, 0.0, false, null, 0L),
            MediaProgressDto(libraryItemId = "dune", duration = 0.0).toBookProgressEntity(),
        )
    }

    @Test
    fun `a record taken off Continue Listening says so, and one that doesn't say isn't`() {
        val hidden = MediaProgressDto(libraryItemId = "dune", currentTime = 30.0, hideFromContinueListening = true)
        val unsaid = MediaProgressDto(libraryItemId = "dune", currentTime = 30.0)
        assertEquals(true, hidden.toBookProgressEntity()?.hiddenFromContinueListening)
        assertEquals(false, unsaid.toBookProgressEntity()?.hiddenFromContinueListening)
    }

    @Test
    fun `a podcast episode's record, or one naming no book, isn't a book's`() {
        assertNull(MediaProgressDto(libraryItemId = "show", episodeId = "ep-1", currentTime = 30.0).toBookProgressEntity())
        assertNull(MediaProgressDto(libraryItemId = "show", mediaItemType = "podcastEpisode").toBookProgressEntity())
        assertNull(MediaProgressDto(libraryItemId = " ", currentTime = 30.0).toBookProgressEntity())
        assertNull(MediaProgressDto(currentTime = 30.0).toBookProgressEntity())
    }
}
