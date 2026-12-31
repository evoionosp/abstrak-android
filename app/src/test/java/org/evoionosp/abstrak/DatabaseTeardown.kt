package org.evoionosp.abstrak

import android.os.Looper
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import org.evoionosp.abstrak.data.library.local.db.AbstrakDatabase
import org.robolectric.Shadows.shadowOf

/**
 * Closes a test's database once everything in [readers] has ended: a read still on its way as it closes throws, and
 * fails the test. The main thread runs meanwhile, as view models end there.
 */
internal fun AbstrakDatabase.closeAfter(readers: List<CoroutineScope>) {
    readers.forEach { it.cancel() }
    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
    while (readers.any { !it.coroutineContext.job.isCompleted }) {
        check(System.nanoTime() < deadline) { "The database is still being read" }
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(1)
    }
    close()
}
