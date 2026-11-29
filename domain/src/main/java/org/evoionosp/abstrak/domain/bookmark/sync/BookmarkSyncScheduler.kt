package org.evoionosp.abstrak.domain.bookmark.sync

/** Sends bookmark changes in the background once the device is online, even after the app is gone. */
interface BookmarkSyncScheduler {
    /** Queues a run after any already queued, so a change made during a run still goes out. */
    fun schedule()

    /** Runs now, skipping a retry's backoff (offline mode just turned off). */
    fun scheduleNow()
}

/** Sends the bookmark changes still waiting, before signing out wipes them. */
fun interface PendingBookmarksFlusher {
    suspend fun flush()
}
