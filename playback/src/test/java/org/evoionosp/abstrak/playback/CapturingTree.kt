package org.evoionosp.abstrak.playback
import java.util.concurrent.CopyOnWriteArrayList
import timber.log.Timber

/** Keeps what is logged while it is planted; a test uproots it when done. */
class CapturingTree : Timber.Tree() {
    data class Entry(
        val priority: Int,
        val message: String,
        val throwable: Throwable?,
        val tag: String? = null,
    )

    val entries = CopyOnWriteArrayList<Entry>()

    override fun log(
        priority: Int,
        tag: String?,
        message: String,
        t: Throwable?,
    ) {
        entries += Entry(priority, message, t, tag)
    }
}
