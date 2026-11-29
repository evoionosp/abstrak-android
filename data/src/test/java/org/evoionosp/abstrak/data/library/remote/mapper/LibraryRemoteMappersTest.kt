package org.evoionosp.abstrak.data.library.remote.mapper
import org.evoionosp.abstrak.data.library.remote.dto.AudioTrackDto
import org.evoionosp.abstrak.data.library.remote.dto.ChapterDto
import org.evoionosp.abstrak.data.library.remote.dto.LibraryDto
import org.evoionosp.abstrak.data.library.remote.dto.LibraryItemDto
import org.evoionosp.abstrak.data.library.remote.dto.LibraryItemMediaDto
import org.evoionosp.abstrak.data.library.remote.dto.LibraryItemMetadataDto
import org.evoionosp.abstrak.data.library.remote.dto.SeriesDto
import org.evoionosp.abstrak.data.library.remote.dto.UserMediaProgressDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryRemoteMappersTest {
    @Test
    fun `library toEntity maps fields and selection`() {
        val entity =
            LibraryDto(
                id = "lib1",
                name = "Audiobooks",
                displayOrder = 2,
                mediaType = "book",
            ).toEntity(isSelected = true)!!
        assertEquals("lib1", entity.id)
        assertEquals("Audiobooks", entity.name)
        assertEquals(2, entity.displayOrder)
        assertTrue(entity.isSelected)
    }

    @Test
    fun `library toEntity returns null for blank id and defaults name and order`() {
        assertNull(LibraryDto(id = "  ", name = "X").toEntity(isSelected = false))
        val entity =
            LibraryDto(
                id = "lib1",
                name = "  ",
                displayOrder = null,
                mediaType = "book",
            ).toEntity(isSelected = false)!!
        assertEquals("Library", entity.name)
        assertEquals(Int.MAX_VALUE, entity.displayOrder)
        assertFalse(entity.isSelected)
    }

    @Test
    fun `isAudiobookLibrary matches book case-insensitively`() {
        assertTrue(LibraryDto(mediaType = "book").isAudiobookLibrary())
        assertTrue(LibraryDto(mediaType = "BOOK").isAudiobookLibrary())
        assertFalse(LibraryDto(mediaType = "podcast").isAudiobookLibrary())
        assertFalse(LibraryDto(mediaType = null).isAudiobookLibrary())
    }

    @Test
    fun `item toEntity maps summary with cover url and author name`() {
        val entity =
            bookItem(
                metadata =
                    LibraryItemMetadataDto(
                        title = "The Fellowship",
                        authorName = "J.R.R. Tolkien",
                        authorNameLF = "Tolkien, J.R.R.",
                        seriesName = "LOTR",
                    ),
            ).toEntity(baseUrl = "https://host", fallbackLibraryId = "lib1")!!
        assertEquals("item1", entity.id)
        assertEquals("lib1", entity.libraryId)
        assertEquals("The Fellowship", entity.title)
        assertEquals("J.R.R. Tolkien", entity.author)
        assertEquals(
            "https://host/api/items/item1/cover?width=400&format=webp",
            entity.coverUrl,
        )
        assertEquals("LOTR", entity.series)
        assertEquals(7265L, entity.durationInSeconds)
    }

    @Test
    fun `item toEntity prefers explicit library id and series list fallback`() {
        val entity =
            bookItem(
                libraryId = "lib9",
                metadata =
                    LibraryItemMetadataDto(
                        title = "T",
                        authorName = "A",
                        series = listOf(SeriesDto(name = "Saga")),
                    ),
            ).toEntity(baseUrl = "https://host/", fallbackLibraryId = "lib1")!!
        assertEquals("lib9", entity.libraryId)
        assertEquals("Saga", entity.series)
    }

    @Test
    fun `item toEntity defaults blank metadata and rejects non-books`() {
        val entity =
            LibraryItemDto(
                id = "item1",
                libraryId = null,
                mediaType = "book",
                media = LibraryItemMediaDto(),
            ).toEntity(baseUrl = "https://host", fallbackLibraryId = "lib1")!!
        assertEquals("Untitled", entity.title)
        assertEquals("Unknown Author", entity.author)
        assertNull(entity.series)
        assertNull(entity.durationInSeconds)
        assertNull(
            bookItem()
                .copy(mediaType = "podcast")
                .toEntity(baseUrl = "https://host", fallbackLibraryId = "lib1"),
        )
        assertNull(
            bookItem()
                .copy(id = " ")
                .toEntity(baseUrl = "https://host", fallbackLibraryId = "lib1"),
        )
    }

    @Test
    fun `item toEntity leaves single names unflipped`() {
        val entity =
            bookItem(
                metadata = LibraryItemMetadataDto(title = "Meditations", authorName = "Plato"),
            ).toEntity(baseUrl = "https://host", fallbackLibraryId = "lib1")!!
        assertEquals("Plato", entity.author)
    }

    @Test
    fun `co-authors keep their names as the server joins them`() {
        val entity =
            bookItem(
                metadata =
                    LibraryItemMetadataDto(
                        title = "Good Omens",
                        authorName = "Terry Pratchett, Neil Gaiman",
                        authorNameLF = "Pratchett, Terry, Gaiman, Neil",
                    ),
            ).toEntity(baseUrl = "https://host", fallbackLibraryId = "lib1")!!
        assertEquals("Terry Pratchett, Neil Gaiman", entity.author)
    }

    @Test
    fun `a last name first author is turned round only when it's the only name sent`() {
        val entity =
            bookItem(
                metadata = LibraryItemMetadataDto(title = "The Fellowship", authorNameLF = "Tolkien, J.R.R."),
            ).toEntity(baseUrl = "https://host", fallbackLibraryId = "lib1")!!
        assertEquals("J.R.R. Tolkien", entity.author)
    }

    @Test
    fun `item toDetailEntity carries description and refresh time`() {
        val detail =
            bookItem(
                metadata =
                    LibraryItemMetadataDto(
                        title = "Dune",
                        authorName = "Frank Herbert",
                        authorNameLF = "Herbert, Frank",
                        description = "Desert epic.",
                    ),
            ).toDetailEntity(
                baseUrl = "https://host",
                fallbackLibraryId = "lib1",
                refreshedAtMillis = 123L,
            )!!
        assertEquals("item1", detail.audiobookId)
        assertEquals("Dune", detail.title)
        assertEquals("Frank Herbert", detail.author)
        assertEquals("Desert epic.", detail.description)
        assertEquals(123L, detail.refreshedAtMillis)
    }

    @Test
    fun `item toDetailEntity drops blank descriptions and nulls with bad summary`() {
        val detail =
            bookItem(
                metadata = LibraryItemMetadataDto(title = "Dune", description = "  "),
            ).toDetailEntity(
                baseUrl = "https://host",
                fallbackLibraryId = "lib1",
                refreshedAtMillis = 1L,
            )!!
        assertNull(detail.description)
        assertNull(
            bookItem().copy(mediaType = "podcast").toDetailEntity(
                baseUrl = "https://host",
                fallbackLibraryId = "lib1",
                refreshedAtMillis = 1L,
            ),
        )
    }

    @Test
    fun `item toDetailEntity carries the book's info from the expanded item`() {
        val detail =
            bookItem(
                metadata =
                    LibraryItemMetadataDto(
                        title = "Aesop's Fables, Volume 07",
                        authorName = "Aesop",
                        subtitle = "  ",
                        narrators = listOf("Kim Braun", " Marian Brown ", "Kim Braun"),
                        narratorName = "ignored when the list is there",
                        seriesName = "Aesop's Fables #7",
                        series = listOf(SeriesDto(name = "Aesop's Fables", sequence = "7")),
                        genres = listOf("Children's Fiction", " ", "Satire"),
                        publishedYear = "1912",
                        language = "English",
                    ),
            ).toDetailEntity(baseUrl = "https://host", fallbackLibraryId = "lib1", refreshedAtMillis = 1L)!!
        assertNull(detail.subtitle)
        assertEquals(listOf("Kim Braun", "Marian Brown"), detail.narrators)
        assertEquals("Aesop's Fables", detail.seriesName)
        assertEquals("7", detail.seriesSequence)
        assertEquals(listOf("Children's Fiction", "Satire"), detail.genres)
        assertEquals("1912", detail.publishedYear)
        assertEquals("English", detail.language)
    }

    @Test
    fun `without the expanded lists, narrators and series come from their joined names`() {
        val detail =
            bookItem(
                metadata =
                    LibraryItemMetadataDto(
                        title = "Dune",
                        narratorName = "Scott Brick, Orlagh Cassidy",
                        seriesName = "Dune Saga #1.5",
                        publishedYear = "0",
                    ),
            ).toDetailEntity(baseUrl = "https://host", fallbackLibraryId = "lib1", refreshedAtMillis = 1L)!!
        assertEquals(listOf("Scott Brick", "Orlagh Cassidy"), detail.narrators)
        assertEquals("Dune Saga", detail.seriesName)
        assertEquals("1.5", detail.seriesSequence)
        assertNull(detail.publishedYear)
        val unnumbered =
            bookItem(metadata = LibraryItemMetadataDto(title = "Dune", seriesName = "Dune Saga"))
                .toDetailEntity(baseUrl = "https://host", fallbackLibraryId = "lib1", refreshedAtMillis = 1L)!!
        assertEquals("Dune Saga", unnumbered.seriesName)
        assertNull(unnumbered.seriesSequence)
    }

    @Test
    fun `the description loses its HTML but keeps its line breaks`() {
        val detail =
            bookItem(
                metadata =
                    LibraryItemMetadataDto(
                        title = "Aesop",
                        description = "<p>Volume 7 of 12.<br />(Summary by Chip)</p><ul><li>One &amp; two</li></ul>",
                        descriptionPlain = "Volume 7 of 12.(Summary by Chip)",
                    ),
            ).toDetailEntity(baseUrl = "https://host", fallbackLibraryId = "lib1", refreshedAtMillis = 1L)!!
        assertEquals("Volume 7 of 12.\n(Summary by Chip)\n• One & two", detail.description)
        val plainOnly =
            bookItem(metadata = LibraryItemMetadataDto(title = "Aesop", descriptionPlain = " Just text. "))
                .toDetailEntity(baseUrl = "https://host", fallbackLibraryId = "lib1", refreshedAtMillis = 1L)!!
        assertEquals("Just text.", plainOnly.description)
    }

    @Test
    fun `named and numeric entities read as their characters, and a stray less-than stays text`() {
        assertEquals(
            "It\u2019s 1\u20132 \u2014 caf\u00E9\u2026 \u2019 \u2014",
            htmlToText("It&rsquo;s 1&ndash;2 &mdash; caf&eacute;&hellip; &#8217; &#x2014;"),
        )
        assertEquals("a < b and c > d", htmlToText("a < b and c > d"))
        // decoded once: an escaped entity stays an entity
        assertEquals("&lt; and &unknown;", htmlToText("&amp;lt; and &unknown;"))
    }

    @Test
    fun `the book's size is its audio files', else the whole item's`() {
        val audio =
            bookItem()
                .let { item -> item.copy(size = 20_000_000L, media = item.media!!.copy(size = 16_186_868L)) }
                .toDetailEntity(baseUrl = "https://host", fallbackLibraryId = "lib1", refreshedAtMillis = 1L)!!
        assertEquals(16_186_868L, audio.sizeBytes)
        val whole =
            bookItem()
                .copy(size = 20_000_000L)
                .toDetailEntity(baseUrl = "https://host", fallbackLibraryId = "lib1", refreshedAtMillis = 1L)!!
        assertEquals(20_000_000L, whole.sizeBytes)
        val none =
            bookItem().copy(size = 0L).toDetailEntity(baseUrl = "https://host", fallbackLibraryId = "lib1", refreshedAtMillis = 1L)!!
        assertNull(none.sizeBytes)
    }

    @Test
    fun `item toChapterEntities sorts by start and reindexes with title fallback`() {
        val chapters =
            bookItem(
                chapters =
                    listOf(
                        ChapterDto(title = "Two", startInSeconds = 100f, endInSeconds = 200f),
                        ChapterDto(title = null, startInSeconds = 0f, endInSeconds = 100f),
                    ),
            ).toChapterEntities(audiobookId = "item1")
        assertEquals(2, chapters.size)
        assertEquals(0, chapters[0].chapterIndex)
        assertEquals("Chapter 2", chapters[0].title)
        assertEquals(0L, chapters[0].startInSeconds)
        assertEquals(1, chapters[1].chapterIndex)
        assertEquals("Two", chapters[1].title)
        assertEquals("item1", chapters[1].audiobookId)
    }

    @Test
    fun `item toChapterEntities defaults missing bounds`() {
        val chapters =
            bookItem(chapters = listOf(ChapterDto(title = "Only", startInSeconds = null)))
                .toChapterEntities(audiobookId = "item1")
        assertEquals(0L, chapters.single().startInSeconds)
        assertNull(chapters.single().endInSeconds)
    }

    @Test
    fun `item toTrackEntities drops url-less tracks and joins remote urls`() {
        val tracks =
            bookItem(
                tracks =
                    listOf(
                        AudioTrackDto(
                            index = null,
                            startOffsetInSeconds = 0f,
                            durationInSeconds = 100f,
                            title = null,
                            contentUrl = "audio/a.mp3",
                            mimeType = null,
                        ),
                        AudioTrackDto(title = "NoUrl", contentUrl = "  "),
                        AudioTrackDto(
                            index = 5,
                            startOffsetInSeconds = 100f,
                            durationInSeconds = 100f,
                            title = "B",
                            contentUrl = "/audio/b.mp3",
                            mimeType = "audio/mpeg",
                        ),
                    ),
            ).toTrackEntities(baseUrl = "https://host", audiobookId = "item1")
        assertEquals(2, tracks.size)
        assertEquals(0, tracks[0].trackIndex)
        assertEquals("Track 1", tracks[0].title)
        assertEquals("https://host/audio/a.mp3", tracks[0].remoteUrl)
        assertEquals(5, tracks[1].trackIndex)
        assertEquals("https://host/audio/b.mp3", tracks[1].remoteUrl)
        assertEquals("audio/mpeg", tracks[1].mimeType)
    }

    @Test
    fun `item toContinueListeningEntity falls back to library and zero progress`() {
        val entity =
            bookItem(libraryId = null, progressLastUpdateMillis = null)
                .toContinueListeningEntity(fallbackLibraryId = "lib1")!!
        assertEquals("item1", entity.audiobookId)
        assertEquals("lib1", entity.libraryId)
        assertEquals(0L, entity.progressLastUpdateMillis)
    }

    @Test
    fun `item toContinueListeningEntity maps the reported playback position`() {
        val entity =
            bookItem(userMediaProgress = UserMediaProgressDto(currentTime = 120.5))
                .toContinueListeningEntity(fallbackLibraryId = "lib1")!!
        assertEquals(120.5, entity.currentTimeSeconds!!, 0.001)
    }

    @Test
    fun `item toContinueListeningEntity leaves position null without progress`() {
        val entity =
            bookItem(userMediaProgress = null)
                .toContinueListeningEntity(fallbackLibraryId = "lib1")!!
        assertNull(entity.currentTimeSeconds)
    }

    @Test
    fun `item toContinueListeningEntity rejects blank ids and non-books`() {
        assertNull(
            bookItem().copy(id = null).toContinueListeningEntity(fallbackLibraryId = "lib1"),
        )
        assertNull(
            bookItem()
                .copy(mediaType = "podcast")
                .toContinueListeningEntity(fallbackLibraryId = "lib1"),
        )
    }

    @Test
    fun `item toContinueListeningEntity skips ebooks`() {
        val ebook = bookItem().copy(media = LibraryItemMediaDto(numTracks = 0, durationInSeconds = 0f))
        assertNull(ebook.toContinueListeningEntity(fallbackLibraryId = "lib1"))
    }

    @Test
    fun `item toEntity counts the tracks of minified items`() {
        assertTrue(itemWith(LibraryItemMediaDto(numTracks = 3, durationInSeconds = 600f)).hasAudioEntity())
        assertFalse(itemWith(LibraryItemMediaDto(numTracks = 0, durationInSeconds = 0f)).hasAudioEntity())
    }

    @Test
    fun `item toEntity reads the track list of expanded items`() {
        val track = AudioTrackDto(contentUrl = "/audio/a.mp3")
        assertTrue(itemWith(LibraryItemMediaDto(tracks = listOf(track))).hasAudioEntity())
        assertFalse(itemWith(LibraryItemMediaDto(tracks = emptyList(), durationInSeconds = 0f)).hasAudioEntity())
    }

    @Test
    fun `item toEntity falls back to the duration and counts unknown media as audio`() {
        assertTrue(itemWith(LibraryItemMediaDto(durationInSeconds = 60f)).hasAudioEntity())
        assertFalse(itemWith(LibraryItemMediaDto(durationInSeconds = 0f)).hasAudioEntity())
        assertTrue(itemWith(LibraryItemMediaDto()).hasAudioEntity())
        assertTrue(itemWith(null).hasAudioEntity())
    }

    private fun itemWith(media: LibraryItemMediaDto?): LibraryItemDto = bookItem().copy(media = media)

    private fun LibraryItemDto.hasAudioEntity(): Boolean = toEntity(baseUrl = "https://host", fallbackLibraryId = "lib1")!!.hasAudio

    private fun bookItem(
        libraryId: String? = "lib1",
        metadata: LibraryItemMetadataDto? =
            LibraryItemMetadataDto(
                title = "Title",
                authorName = "Author",
            ),
        chapters: List<ChapterDto>? = null,
        tracks: List<AudioTrackDto>? = null,
        progressLastUpdateMillis: Long? = 42L,
        userMediaProgress: UserMediaProgressDto? = null,
    ): LibraryItemDto =
        LibraryItemDto(
            id = "item1",
            libraryId = libraryId,
            mediaType = "book",
            media =
                LibraryItemMediaDto(
                    durationInSeconds = 7265f,
                    chapters = chapters,
                    tracks = tracks,
                    metadata = metadata,
                ),
            progressLastUpdateMillis = progressLastUpdateMillis,
            userMediaProgress = userMediaProgress,
        )
}
