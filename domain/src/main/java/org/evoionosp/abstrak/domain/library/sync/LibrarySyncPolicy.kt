package org.evoionosp.abstrak.domain.library.sync

enum class SyncFreshness {
    /** Synced within the last [LibrarySyncPolicy.INTERVAL_MILLIS]. */
    RECENT,

    /** The daily sync is overdue, by up to a day. */
    AGING,

    /** Not synced for more than [LibrarySyncPolicy.OUTDATED_AFTER_MILLIS], or never. */
    OUTDATED,
}

/** Automatic syncs run at most once per [INTERVAL_MILLIS]; a pull to refresh syncs at any time. */
object LibrarySyncPolicy {
    const val INTERVAL_MILLIS: Long = 24L * 60 * 60 * 1000

    const val OUTDATED_AFTER_MILLIS: Long = 2 * INTERVAL_MILLIS

    /** Due when never synced, synced [INTERVAL_MILLIS] ago or more, or the clock moved back before the last sync. */
    fun isDue(
        lastSyncedAtMillis: Long?,
        nowMillis: Long,
    ): Boolean {
        if (lastSyncedAtMillis == null) return true
        val elapsed = nowMillis - lastSyncedAtMillis
        return elapsed < 0 || elapsed >= INTERVAL_MILLIS
    }

    fun freshness(
        lastSyncedAtMillis: Long?,
        nowMillis: Long,
    ): SyncFreshness {
        if (lastSyncedAtMillis == null) return SyncFreshness.OUTDATED
        val elapsed = (nowMillis - lastSyncedAtMillis).coerceAtLeast(0)
        return when {
            elapsed < INTERVAL_MILLIS -> SyncFreshness.RECENT
            elapsed <= OUTDATED_AFTER_MILLIS -> SyncFreshness.AGING
            else -> SyncFreshness.OUTDATED
        }
    }
}
