package org.evoionosp.abstrak.data.audiobook.local.dao

import app.cash.turbine.test
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookDetailEntity
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookTrackEntity
import org.evoionosp.abstrak.data.library.local.db.AbstrakDatabase
import org.evoionosp.abstrak.data.test.TestDatabase
import org.evoionosp.abstrak.data.test.testTrackDownloadEntity
import org.evoionosp.abstrak.domain.download.model.DownloadStatus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AudiobookDetailDaoTest {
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
    fun `the tracks the downloads are checked against don't re-read when only a download changes`() =
        runTest {
            val tracks = database.audiobookDetailDao()
            val downloads = database.trackDownloadDao()
            tracks.upsertDetail(
                AudiobookDetailEntity(
                    audiobookId = "book-1",
                    libraryId = "lib-1",
                    title = "Dune",
                    author = "Frank Herbert",
                    coverUrl = "https://example.com/book-1.jpg",
                    series = null,
                    durationInSeconds = 1200L,
                    description = null,
                    refreshedAtMillis = 0L,
                ),
            )
            tracks.upsertTracks(listOf(track(0)))
            tracks.observeAllTracks().test {
                assertEquals(listOf(0), awaitItem().map { it.trackIndex })
                downloads.upsert(testTrackDownloadEntity(status = DownloadStatus.DOWNLOADING))
                // once the downloads' own observers have seen that change, so has every query on it
                downloads.observeForBook("book-1").test {
                    assertEquals(DownloadStatus.DOWNLOADING.name, awaitItem().single().status)
                    cancelAndIgnoreRemainingEvents()
                }
                tracks.upsertTracks(listOf(track(1)))
                // the next list is the track change; a re-read for the download would have come first
                assertEquals(listOf(0, 1), awaitItem().map { it.trackIndex }.sorted())
                cancelAndIgnoreRemainingEvents()
            }
        }

    private fun track(index: Int) =
        AudiobookTrackEntity(
            audiobookId = "book-1",
            trackIndex = index,
            startOffsetInSeconds = index * 600L,
            durationInSeconds = 600L,
            title = "Track $index",
            remoteUrl = "https://example.com/api/items/book-1/file/$index",
            mimeType = "audio/mpeg",
        )
}
