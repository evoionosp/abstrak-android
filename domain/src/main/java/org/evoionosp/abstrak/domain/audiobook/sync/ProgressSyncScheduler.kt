package org.evoionosp.abstrak.domain.audiobook.sync

interface ProgressSyncScheduler {
    /** Delivers queued progress once the network allows, leaving a delivery already pending as it is. */
    fun schedule()

    /** Like [schedule], but replaces a pending delivery that may be waiting out a retry backoff. */
    fun scheduleNow()
}
