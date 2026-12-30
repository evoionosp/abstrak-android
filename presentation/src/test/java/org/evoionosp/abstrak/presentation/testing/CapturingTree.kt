package org.evoionosp.abstrak.presentation.testing
import java.util.concurrent.CopyOnWriteArrayList
import timber.log.Timber

/** Keeps what is logged while it is planted; a test uproots it when done. */
class CapturingTree : Timber.Tree() {
    data class Entry(
        val priority: Int,
        val message: String,
        val throwable: Throwable?,
    )

    val entries = CopyOnWriteArrayList<Entry>()

    override fun log(
        priority: Int,
        tag: String?,
        message: String,
        t: Throwable?,
    ) {
        entries += Entry(priority, message, t)
    }
}
