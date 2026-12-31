package org.evoionosp.abstrak.data.audiobook.local.dao

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookEntity
import org.evoionosp.abstrak.data.library.local.db.AbstrakDatabase
import org.evoionosp.abstrak.data.test.TestDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AudiobookDaoTest {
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
    fun `books go by title, whatever its case, and the ones without a title come last`() =
        runTest {
            val dao = database.audiobookDao()
            dao.upsertAudiobooks(listOf("", "Zorba", "emma", "Dune").map(::book))
            val expected = listOf("Dune", "emma", "Zorba", "")
            assertEquals(expected, dao.observeAudiobooks("lib-1").first().map { it.title })
            assertEquals(expected, dao.observeAllAudiobooks().first().map { it.title })
            assertEquals(expected, dao.getAudiobooks("lib-1").map { it.title })
        }

    private fun book(title: String) =
        AudiobookEntity(
            id = "book-$title",
            libraryId = "lib-1",
            title = title,
            author = "",
            coverUrl = "",
            series = null,
            durationInSeconds = null,
        )
}
