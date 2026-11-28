package org.evoionosp.abstrak.data.library.local.db

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookDetailEntity
import org.evoionosp.abstrak.data.test.TestDatabase
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StringListConvertersTest {
    private val converters = StringListConverters()

    @Test
    fun `a list goes into one column and comes back the same, an empty one too`() {
        val names = listOf("Kim Braun", "Marian Brown, Jr.", "fenchurch")
        assertEquals(names, converters.toList(converters.fromList(names)))
        assertEquals(emptyList<String>(), converters.toList(converters.fromList(emptyList())))
    }

    @Test
    fun `a book's narrators and genres survive the database`() =
        runTest {
            val database = TestDatabase.create()
            val detail =
                AudiobookDetailEntity(
                    audiobookId = "book-1",
                    libraryId = "lib-1",
                    title = "Aesop's Fables, Volume 07",
                    author = "Aesop",
                    coverUrl = "",
                    series = "Aesop's Fables #7",
                    durationInSeconds = 2020L,
                    description = null,
                    refreshedAtMillis = 1L,
                    narrators = listOf("Kim Braun", "Marian Brown"),
                    seriesName = "Aesop's Fables",
                    seriesSequence = "7",
                    genres = listOf("Children's Fiction", "Satire"),
                    publishedYear = "1912",
                    language = "English",
                    sizeBytes = 16_186_868L,
                )
            database.audiobookDetailDao().upsertDetail(detail)
            assertEquals(detail, database.audiobookDetailDao().observeDetail("lib-1", "book-1").first())
            database.close()
        }
}
