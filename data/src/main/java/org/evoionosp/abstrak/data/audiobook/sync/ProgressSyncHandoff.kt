package org.evoionosp.abstrak.data.audiobook.sync

import androidx.work.ExistingWorkPolicy

/** The final queue check and a producer's enqueue share this lock, never a send. */
internal object ProgressSyncHandoff {
    private val lock = Any()
    private var currentRun: Any? = null
    private var finishing = false

    data class Completion(
        val queued: Int,
        val finished: Boolean,
    )

    fun start(): Any =
        synchronized(lock) {
            Any().also {
                currentRun = it
                finishing = false
            }
        }

    fun finish(
        run: Any,
        queued: () -> Int,
    ): Completion =
        synchronized(lock) {
            val remaining = queued()
            val finished = run === currentRun && remaining == 0
            if (finished) finishing = true
            Completion(remaining, finished)
        }

    fun schedule(enqueue: (ExistingWorkPolicy) -> Unit) {
        synchronized(lock) {
            val run = currentRun
            val replace = finishing
            enqueue(if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP)
            // One replacement owns the handoff; later enqueues keep its successor.
            if (replace && run === currentRun) finishing = false
        }
    }
}
