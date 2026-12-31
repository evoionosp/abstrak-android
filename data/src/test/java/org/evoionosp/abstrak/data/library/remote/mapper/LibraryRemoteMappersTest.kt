package org.evoionosp.abstrak.data.library.remote.mapper
import org.evoionosp.abstrak.data.library.remote.dto.AudioTrackDto
import org.evoionosp.abstrak.data.library.remote.dto.ChapterDto
import org.evoionosp.abstrak.data.library.remote.dto.LibraryDto
import org.evoionosp.abstrak.data.library.remote.dto.LibraryItemDto
import org.evoionosp.abstrak.data.library.remote.dto.LibraryItemMediaDto
import org.evoionosp.abstrak.data.library.remote.dto.LibraryItemMetadataDto
import org.evoionosp.abstrak.data.library.remote.dto.SeriesDto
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
    fun `library toEntity returns null for blank id, stores no words for a blank name, and defaults the order`() {
        assertNull(LibraryDto(id = "  ", name = "X").toEntity(isSelected = false))
        val entity =
            LibraryDto(
                id = "lib1",
                name = "  ",
                displayOrder = null,
                mediaType = "book",
            ).toEntity(isSelected = false)!!
        assertEquals("", entity.name)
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
    fun `a cover's address carries when the server last changed the book, so a changed book's cover is a new one`() {
        val before = bookItem().copy(updatedAt = 1_000L).toEntity(baseUrl = "https://host", fallbackLibraryId = "lib1")!!
        val after = bookItem().copy(updatedAt = 2_000L).toEntity(baseUrl = "https://host", fallbackLibraryId = "lib1")!!
        assertEquals("https://host/api/items/item1/cover?width=400&format=webp&ts=1000", before.coverUrl)
        assertEquals("https://host/api/items/item1/cover?width=400&format=webp&ts=2000", after.coverUrl)
        val detail = bookItem().copy(updatedAt = 2_000L).toDetailEntity("https://host", "lib1", refreshedAtMillis = 0L)!!
        assertEquals(after.coverUrl, detail.coverUrl)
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
    fun `item toEntity stores no words for names the server doesn't have, and rejects non-books`() {
        val entity =
            LibraryItemDto(
                id = "item1",
                libraryId = null,
                mediaType = "book",
                media = LibraryItemMediaDto(),
            ).toEntity(baseUrl = "https://host", fallbackLibraryId = "lib1")!!
        assertEquals("", entity.title)
        assertEquals("", entity.author)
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
    fun `the book and its details keep when the server last changed the item`() {
        val item = bookItem().copy(updatedAt = 1_700_000_000_000L)
        assertEquals(1_700_000_000_000L, item.toEntity(baseUrl = "https://host", fallbackLibraryId = "lib1")!!.updatedAtMillis)
        assertEquals(
            1_700_000_000_000L,
            item.toDetailEntity(baseUrl = "https://host", fallbackLibraryId = "lib1", refreshedAtMillis = 0L)!!.updatedAtMillis,
        )
        assertNull(bookItem().toEntity(baseUrl = "https://host", fallbackLibraryId = "lib1")!!.updatedAtMillis)
    }

    @Test
    fun `the book keeps when it was added to the library`() {
        val item = bookItem().copy(addedAt = 1_600_000_000_000L)
        assertEquals(1_600_000_000_000L, item.toEntity(baseUrl = "https://host", fallbackLibraryId = "lib1")!!.addedAtMillis)
        assertNull(bookItem().toEntity(baseUrl = "https://host", fallbackLibraryId = "lib1")!!.addedAtMillis)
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
    fun `the description keeps its HTML, for Book Details to draw`() {
        val html = "<p>Volume 7 of 12.<br />(Summary by <b>Chip</b>)</p><ul><li>One &amp; two</li></ul>"
        val detail =
            bookItem(
                metadata =
                    LibraryItemMetadataDto(
                        title = "Aesop",
                        description = "  $html\n",
                        descriptionPlain = "Volume 7 of 12.(Summary by Chip)",
                    ),
            ).toDetailEntity(baseUrl = "https://host", fallbackLibraryId = "lib1", refreshedAtMillis = 1L)!!
        assertEquals(html, detail.description)
    }

    @Test
    fun `without HTML to show, the description is the server's plain version`() {
        fun description(
            html: String?,
            plain: String?,
        ) = bookItem(metadata = LibraryItemMetadataDto(title = "Aesop", description = html, descriptionPlain = plain))
            .toDetailEntity(baseUrl = "https://host", fallbackLibraryId = "lib1", refreshedAtMillis = 1L)!!
            .description
        assertEquals("Just text.", description(html = null, plain = " Just text. "))
        assertEquals("Just text.", description(html = "<p></p><div><br></div><p>&nbsp;</p>", plain = "Just text."))
        assertNull(description(html = "<p> </p>", plain = null))
        assertNull(description(html = null, plain = "  "))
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
    fun `item toChapterEntities sorts by start and reindexes, a title the server doesn't have staying empty`() {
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
        assertEquals("", chapters[0].title)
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
        assertEquals("", tracks[0].title)
        assertEquals("https://host/audio/a.mp3", tracks[0].remoteUrl)
        assertEquals(5, tracks[1].trackIndex)
        assertEquals("https://host/audio/b.mp3", tracks[1].remoteUrl)
        assertEquals("audio/mpeg", tracks[1].mimeType)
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
        )
}
