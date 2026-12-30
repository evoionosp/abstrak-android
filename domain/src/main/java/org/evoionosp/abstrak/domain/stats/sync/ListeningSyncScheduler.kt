package org.evoionosp.abstrak.domain.stats.sync

/** Sends the listening the server doesn't have in the background, once online, even after the app is gone. */
interface ListeningSyncScheduler {
    /** Queues a run after any already queued. */
    fun schedule()

    /** Runs now, skipping a retry's backoff. */
    fun scheduleNow()

    /** Runs once a pause that starts now has lasted long enough to end its session. */
    fun scheduleAfterPause()
}

/** Sends the listening still waiting, before signing out wipes it. */
fun interface PendingListeningFlusher {
    suspend fun flush()
}
