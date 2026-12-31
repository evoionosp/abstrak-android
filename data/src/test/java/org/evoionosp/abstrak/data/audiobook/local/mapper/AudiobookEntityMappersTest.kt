package org.evoionosp.abstrak.data.audiobook.local.mapper
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookChapterEntity
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookDetailEntity
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookEntity
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookTrackEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AudiobookEntityMappersTest {
    @Test
    fun `entity toDomain preserves summary fields`() {
        val audiobook =
            AudiobookEntity(
                id = "item1",
                libraryId = "lib1",
                title = "Dune",
                author = "Frank Herbert",
                coverUrl = "https://host/cover",
                series = "Dune Saga",
                durationInSeconds = 7265L,
                updatedAtMillis = 1_700_000_000_000L,
                addedAtMillis = 1_600_000_000_000L,
            ).toDomain()
        assertEquals("item1", audiobook.id)
        assertEquals("lib1", audiobook.libraryId)
        assertEquals("Dune", audiobook.title)
        assertEquals("Frank Herbert", audiobook.author)
        assertEquals("https://host/cover", audiobook.coverUrl)
        assertEquals("Dune Saga", audiobook.series)
        assertEquals(7265L, audiobook.durationInSeconds)
        assertEquals(1_700_000_000_000L, audiobook.updatedAtMillis)
        assertEquals(1_600_000_000_000L, audiobook.addedAtMillis)
    }

    @Test
    fun `detail toDomain maps book chapters tracks and refresh time`() {
        val detail =
            AudiobookDetailEntity(
                audiobookId = "item1",
                libraryId = "lib1",
                title = "Dune",
                author = "Frank Herbert",
                coverUrl = "https://host/cover",
                series = null,
                durationInSeconds = 200L,
                description = "Desert epic.",
                refreshedAtMillis = 99L,
                narrators = listOf("Scott Brick"),
                seriesName = "Dune Saga",
                seriesSequence = "1",
                genres = listOf("Science Fiction"),
                publishedYear = "1965",
                language = "English",
                sizeBytes = 512_000_000L,
                updatedAtMillis = 1_700_000_000_000L,
            ).toDomain(
                chapters =
                    listOf(
                        AudiobookChapterEntity(
                            audiobookId = "item1",
                            chapterIndex = 0,
                            title = "One",
                            startInSeconds = 0L,
                            endInSeconds = 100L,
                        ),
                    ),
                tracks =
                    listOf(
                        AudiobookTrackEntity(
                            audiobookId = "item1",
                            trackIndex = 0,
                            startOffsetInSeconds = 0L,
                            durationInSeconds = 200L,
                            title = "Part 1",
                            remoteUrl = "https://host/audio.mp3",
                            mimeType = "audio/mpeg",
                        ),
                    ),
            )
        assertEquals("item1", detail.audiobook.id)
        assertEquals("Dune", detail.audiobook.title)
        assertNull(detail.audiobook.series)
        assertEquals("Desert epic.", detail.description)
        assertEquals(99L, detail.refreshedAtMillis)
        assertEquals(1_700_000_000_000L, detail.updatedAtMillis)
        assertEquals(1_700_000_000_000L, detail.audiobook.updatedAtMillis)
        assertEquals("One", detail.chapters.single().title)
        assertEquals(100L, detail.chapters.single().endInSeconds)
        assertEquals("https://host/audio.mp3", detail.tracks.single().remoteUrl)
        assertEquals("audio/mpeg", detail.tracks.single().mimeType)
        assertEquals(listOf("Scott Brick"), detail.narrators)
        assertEquals("Dune Saga" to "1", detail.seriesName to detail.seriesSequence)
        assertEquals(listOf("Science Fiction"), detail.genres)
        assertEquals("1965" to "English", detail.publishedYear to detail.language)
        assertEquals(512_000_000L, detail.sizeBytes)
    }

    @Test
    fun `a name stored empty is one the server doesn't have, and so is the author earlier versions put in its place`() {
        val nameless = AudiobookEntity("item1", "lib1", title = "", author = "", coverUrl = "", series = null, durationInSeconds = null)
        assertEquals(null to null, nameless.toDomain().let { it.title to it.author })
        assertNull(nameless.copy(author = "Unknown Author").toDomain().author)
        assertEquals("Unknown Soldier", nameless.copy(author = "Unknown Soldier").toDomain().author)
        val detail =
            AudiobookDetailEntity(
                audiobookId = "item1",
                libraryId = "lib1",
                title = "",
                author = "Unknown Author",
                coverUrl = "",
                series = null,
                durationInSeconds = null,
                description = null,
                refreshedAtMillis = 0L,
            ).toDomain(
                chapters = listOf(AudiobookChapterEntity("item1", chapterIndex = 0, title = "", startInSeconds = 0L, endInSeconds = null)),
                tracks =
                    listOf(
                        AudiobookTrackEntity(
                            audiobookId = "item1",
                            trackIndex = 0,
                            startOffsetInSeconds = 0L,
                            durationInSeconds = 200L,
                            title = "",
                            remoteUrl = "https://host/audio.mp3",
                            mimeType = null,
                        ),
                    ),
            )
        assertEquals(null to null, detail.audiobook.let { it.title to it.author })
        assertNull(detail.chapters.single().title)
        assertNull(detail.tracks.single().title)
    }
}
