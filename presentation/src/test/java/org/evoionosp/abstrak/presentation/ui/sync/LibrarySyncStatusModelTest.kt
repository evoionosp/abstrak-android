package org.evoionosp.abstrak.presentation.ui.sync
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.SyncStatus
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogAvailability
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LibrarySyncStatusModelTest {
    @Test
    fun `a sync or a network not read yet draws no cloud, and a known one draws its status`() {
        assertNull(librarySyncStatusModel(SyncIndicator.Unknown, CatalogAvailability(), NOW))
        assertNull(librarySyncStatusModel(SyncIndicator.Known(SyncStatus.Idle), CatalogAvailability.Unknown, NOW))
        assertEquals(
            librarySyncStatusModel(SyncStatus.Idle, isOnline = false, NOW),
            librarySyncStatusModel(SyncIndicator.Known(SyncStatus.Idle), CatalogAvailability(isOnline = false), NOW),
        )
    }

    @Test
    fun `a running sync shows as syncing`() {
        assertEquals(
            LibrarySyncStatusModel(LibrarySyncTone.SYNCING, LibrarySyncLabel.Syncing),
            librarySyncStatusModel(SyncStatus.Syncing(lastSyncedAtMillis = NOW - 3 * DAY), isOnline = true, NOW),
        )
    }

    @Test
    fun `within a day of the last sync it is recent and counts minutes, then hours`() {
        assertEquals(model(LibrarySyncTone.RECENT, LibrarySyncLabel.JustNow), at(NOW - 59_000))
        assertEquals(model(LibrarySyncTone.RECENT, LibrarySyncLabel.MinutesAgo(1)), at(NOW - MINUTE))
        assertEquals(model(LibrarySyncTone.RECENT, LibrarySyncLabel.MinutesAgo(59)), at(NOW - HOUR + 1))
        assertEquals(model(LibrarySyncTone.RECENT, LibrarySyncLabel.HoursAgo(1)), at(NOW - HOUR))
        assertEquals(model(LibrarySyncTone.RECENT, LibrarySyncLabel.HoursAgo(23)), at(NOW - DAY + 1))
    }

    @Test
    fun `from a day to two days it is aging, counted in days`() {
        assertEquals(model(LibrarySyncTone.AGING, LibrarySyncLabel.DaysAgo(1)), at(NOW - DAY))
        assertEquals(model(LibrarySyncTone.AGING, LibrarySyncLabel.DaysAgo(2)), at(NOW - 2 * DAY))
    }

    @Test
    fun `after two days, or never synced, it is outdated`() {
        assertEquals(model(LibrarySyncTone.OUTDATED, LibrarySyncLabel.DaysAgo(2)), at(NOW - 2 * DAY - 1))
        assertEquals(
            model(LibrarySyncTone.OUTDATED, LibrarySyncLabel.Never),
            librarySyncStatusModel(SyncStatus.Idle, isOnline = true, NOW),
        )
        assertEquals(
            model(LibrarySyncTone.OUTDATED, LibrarySyncLabel.Never),
            librarySyncStatusModel(SyncStatus.Failed(CatalogError.NETWORK), isOnline = true, NOW),
        )
    }

    @Test
    fun `a failed sync still reads by the last successful one`() {
        assertEquals(
            model(LibrarySyncTone.RECENT, LibrarySyncLabel.HoursAgo(2)),
            librarySyncStatusModel(SyncStatus.Stale(NOW - 2 * HOUR, CatalogError.CONNECTIVITY_UNAVAILABLE), isOnline = true, NOW),
        )
    }

    @Test
    fun `offline it is neutral however fresh the last sync, and still says when that was`() {
        assertEquals(model(LibrarySyncTone.OFFLINE, LibrarySyncLabel.HoursAgo(2)), at(NOW - 2 * HOUR, isOnline = false))
        assertEquals(model(LibrarySyncTone.OFFLINE, LibrarySyncLabel.DaysAgo(3)), at(NOW - 3 * DAY, isOnline = false))
        assertEquals(
            model(LibrarySyncTone.OFFLINE, LibrarySyncLabel.Never),
            librarySyncStatusModel(SyncStatus.Idle, isOnline = false, NOW),
        )
    }

    @Test
    fun `offline a sync that was running reads by the last finished one`() {
        assertEquals(
            model(LibrarySyncTone.OFFLINE, LibrarySyncLabel.HoursAgo(5)),
            librarySyncStatusModel(SyncStatus.Syncing(lastSyncedAtMillis = NOW - 5 * HOUR), isOnline = false, NOW),
        )
    }

    private fun at(
        lastSyncedAtMillis: Long,
        isOnline: Boolean = true,
    ) = librarySyncStatusModel(SyncStatus.Success(lastSyncedAtMillis), isOnline, NOW)

    private fun model(
        tone: LibrarySyncTone,
        label: LibrarySyncLabel,
    ) = LibrarySyncStatusModel(tone, label)

    private companion object {
        const val NOW = 1_700_000_000_000L
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE
        const val DAY = 24 * HOUR
    }
}
