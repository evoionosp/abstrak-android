package org.evoionosp.abstrak.data.bookmark

import org.evoionosp.abstrak.data.bookmark.local.BookmarkEntity
import org.evoionosp.abstrak.data.bookmark.local.BookmarkSyncState
import org.evoionosp.abstrak.data.bookmark.remote.bookmarkTimePathValue
import org.evoionosp.abstrak.data.bookmark.remote.dto.BookmarkDto
import org.evoionosp.abstrak.data.bookmark.repository.BookmarkMerge
import org.evoionosp.abstrak.data.bookmark.repository.ServerBookmark
import org.evoionosp.abstrak.data.bookmark.repository.toServerBookmark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BookmarkMergeTest {
    private fun local(
        time: Double,
        state: BookmarkSyncState,
        title: String = "Local $time",
    ) = BookmarkEntity("book", time, title, createdAtMillis = 1L, syncState = state, changedAtMillis = 5L)

    private fun server(
        time: Double,
        title: String = "Server $time",
    ) = ServerBookmark("book", time, title, createdAtMillis = 2L)

    @Test
    fun `a bookmark only the server has is added, synced`() {
        val result = BookmarkMerge.merge(emptyList(), listOf(server(10.0)), nowMillis = 99L)
        assertEquals(
            listOf(BookmarkEntity("book", 10.0, "Server 10.0", 2L, BookmarkSyncState.SYNCED, changedAtMillis = 99L)),
            result.upserts,
        )
        assertEquals(emptyList<BookmarkEntity>(), result.deletes)
    }

    @Test
    fun `the server's copy replaces a synced bookmark, and an unchanged one is left alone`() {
        val changed = BookmarkMerge.merge(listOf(local(10.0, BookmarkSyncState.SYNCED)), listOf(server(10.0)), 99L)
        assertEquals(listOf(BookmarkEntity("book", 10.0, "Server 10.0", 2L, BookmarkSyncState.SYNCED, 5L)), changed.upserts)
        val same =
            BookmarkMerge.merge(
                listOf(BookmarkEntity("book", 10.0, "Server 10.0", 2L, BookmarkSyncState.SYNCED, 5L)),
                listOf(server(10.0)),
                99L,
            )
        assertEquals(emptyList<BookmarkEntity>(), same.upserts)
    }

    @Test
    fun `a change still waiting on the device wins over the server's copy`() {
        val pending =
            listOf(
                local(10.0, BookmarkSyncState.PENDING_CREATE),
                local(20.0, BookmarkSyncState.PENDING_RENAME),
                local(30.0, BookmarkSyncState.PENDING_DELETE),
            )
        val result = BookmarkMerge.merge(pending, listOf(server(10.0), server(20.0), server(30.0)), 99L)
        assertEquals(emptyList<BookmarkEntity>(), result.upserts)
        assertEquals(emptyList<BookmarkEntity>(), result.deletes)
    }

    @Test
    fun `what the server no longer lists goes, except a bookmark it hasn't been sent yet`() {
        val all =
            listOf(
                local(10.0, BookmarkSyncState.SYNCED),
                local(20.0, BookmarkSyncState.PENDING_RENAME),
                local(30.0, BookmarkSyncState.PENDING_DELETE),
                local(40.0, BookmarkSyncState.PENDING_CREATE),
            )
        val result = BookmarkMerge.merge(all, emptyList(), 99L)
        assertEquals(listOf(10.0, 20.0, 30.0), result.deletes.map { it.timeSeconds })
    }

    @Test
    fun `a fractional second from another app is kept exactly`() {
        val result = BookmarkMerge.merge(emptyList(), listOf(server(12.345)), 99L)
        assertEquals(12.345, result.upserts.single().timeSeconds, 0.0)
        assertEquals("12.345", bookmarkTimePathValue(12.345))
    }

    @Test
    fun `a time goes into a URL in full, without a trailing zero or an exponent`() {
        assertEquals("252", bookmarkTimePathValue(252.0))
        assertEquals("12.5", bookmarkTimePathValue(12.5))
        assertEquals("10000000", bookmarkTimePathValue(1.0e7))
        assertEquals("0", bookmarkTimePathValue(0.0))
    }

    @Test
    fun `a server bookmark without a book or a usable time is skipped, and a missing title reads empty`() {
        assertNull(BookmarkDto(libraryItemId = null, title = "t", time = 1.0).toServerBookmark())
        assertNull(BookmarkDto(libraryItemId = "book", title = "t", time = null).toServerBookmark())
        assertNull(BookmarkDto(libraryItemId = "book", title = "t", time = -1.0).toServerBookmark())
        assertEquals(
            ServerBookmark("book", 3.0, "", 0L),
            BookmarkDto(libraryItemId = "book", title = null, time = 3.0, createdAt = null).toServerBookmark(),
        )
    }
}
