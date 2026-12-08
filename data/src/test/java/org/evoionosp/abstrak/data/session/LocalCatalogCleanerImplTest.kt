package org.evoionosp.abstrak.data.session
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookEntity
import org.evoionosp.abstrak.data.audiobook.local.entity.BookProgressEntity
import org.evoionosp.abstrak.data.library.local.db.AbstrakDatabase
import org.evoionosp.abstrak.data.library.local.entity.LibraryEntity
import org.evoionosp.abstrak.data.test.TestDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LocalCatalogCleanerImplTest {
    private lateinit var database: AbstrakDatabase

    @Before
    fun setUp() {
        database = TestDatabase.create()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `clear drops every catalog table`() =
        runTest {
            database.libraryDao().upsertLibraries(
                listOf(LibraryEntity(id = "lib-1", name = "Books", displayOrder = 0, isSelected = true)),
            )
            database.audiobookDao().upsertAudiobooks(
                listOf(
                    AudiobookEntity(
                        id = "book-1",
                        libraryId = "lib-1",
                        title = "Dune",
                        author = "Frank Herbert",
                        coverUrl = "https://example.com/cover.jpg",
                        series = null,
                        durationInSeconds = 3600L,
                    ),
                ),
            )
            database.bookProgressDao().upsert(
                BookProgressEntity("book-1", 600.0, 3_600.0, 600.0 / 3_600.0, false, null, lastUpdateMillis = 42L),
            )
            LocalCatalogCleanerImpl(database, Dispatchers.Unconfined).clear()
            assertEquals(0, database.libraryDao().countLibraries())
            assertEquals(0, database.audiobookDao().countByLibraryId("lib-1"))
            // the account's progress goes with it, at a logout as at a switch to another account
            assertTrue(database.bookProgressDao().getAll().isEmpty())
            assertTrue(
                database
                    .bookProgressDao()
                    .observeContinueListening("lib-1", limit = 50)
                    .first()
                    .isEmpty(),
            )
        }
}
