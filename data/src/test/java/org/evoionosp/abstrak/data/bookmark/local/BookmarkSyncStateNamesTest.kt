package org.evoionosp.abstrak.data.bookmark.local

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * BookmarkDao's queries name sync states as text ('SYNCED', 'PENDING_DELETE'), the way Room stores
 * the enum. Renaming a state would leave those queries matching nothing; this fails first.
 */
class BookmarkSyncStateNamesTest {
    @Test
    fun `the states the queries name are the enum's`() {
        val queried = listOf("SYNCED", "PENDING_CREATE", "PENDING_RENAME", "PENDING_DELETE")
        assertEquals(queried.sorted(), BookmarkSyncState.entries.map { it.name }.sorted())
    }
}
