package org.evoionosp.abstrak.playback.connection

import androidx.media3.common.MediaMetadata
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookDetail
import org.evoionosp.abstrak.domain.audiobook.playback.PlaybackPositionCalculator
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.testing.EnglishNames
import org.evoionosp.abstrak.domain.testing.testAudiobook
import org.evoionosp.abstrak.domain.testing.testDetail
import org.evoionosp.abstrak.domain.testing.testTrack
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What the notification, the lock screen and a car show of a book. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BookMediaItemsTest {
    private val items = BookMediaItems(PlaybackPositionCalculator(), EnglishNames)
    private val dune = testAudiobook().copy(title = "Dune", author = "Frank Herbert")
    private val nameless = testAudiobook().copy(title = null, author = null)
    private val tracks = listOf(testTrack(index = 1), testTrack(index = 2, startOffsetInSeconds = 300))
    private val chapters =
        listOf(
            AudiobookChapter("Arrakis", startInSeconds = 0, endInSeconds = 300),
            AudiobookChapter(title = null, startInSeconds = 300, endInSeconds = 600),
        )

    @Test
    fun `each audio file goes by the chapter it starts in, one without a title by its number`() {
        assertEquals(
            listOf(Shown("Dune", "Frank Herbert", "Arrakis"), Shown("Dune", "Frank Herbert", "Chapter 2")),
            shown(dune, testDetail(dune, tracks, chapters)),
        )
    }

    @Test
    fun `without chapters it goes by its own name, or its place among the book's files`() {
        val files = listOf(tracks[0].copy(title = "dune-01"), tracks[1].copy(title = null))
        assertEquals(listOf("dune-01", "Track 2"), shown(dune, testDetail(dune, files)).map { it.part })
    }

    @Test
    fun `a book the server has no title and no author for says so`() {
        assertEquals(Shown("Untitled", "Unknown Author", "Arrakis"), shown(nameless, testDetail(nameless, tracks, chapters)).first())
    }

    @Test
    fun `the resumption controls name the chapter the listener is in, as the notification would`() {
        val detail = testDetail(nameless, tracks, chapters)
        val item = items.forResumptionControls(nameless, detail, tracks[1], positionSeconds = 400.0, cover = null)
        assertEquals(Shown("Untitled", "Unknown Author", "Chapter 2"), item.mediaMetadata.shown())
    }

    private data class Shown(
        val title: String,
        val author: String,
        val part: String,
    )

    private fun shown(
        audiobook: Audiobook,
        detail: AudiobookDetail,
    ): List<Shown> {
        val session = LoginSession("token", null, "user-1", "demo", "https://example.com")
        val book = LoadedBook(audiobook, detail, totalSeconds = 600.0, localTracks = emptyMap(), session, CoroutineScope(Job()))
        return items.of(book).map { it.mediaMetadata.shown() }
    }

    private fun MediaMetadata.shown(): Shown {
        assertEquals(title, displayTitle)
        assertEquals(title, albumTitle)
        assertEquals(artist, subtitle)
        return Shown(title.toString(), albumArtist.toString(), artist.toString())
    }
}
