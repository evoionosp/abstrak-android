package org.evoionosp.abstrak.data.audiobook.repository

/** Called under the repository's progress-record lock. Fences live only while older reads can still answer. */
internal class ProgressReadFences {
    private val active = sortedSetOf<Long>()
    private val books = HashMap<String, Long>()
    private val bulk = mutableListOf<BulkAbsence>()

    private data class BulkAbsence(
        val readOrder: Long,
        val present: Set<String>,
    )

    fun started(readOrder: Long) {
        active.add(readOrder)
    }

    fun finished(readOrder: Long) {
        active.remove(readOrder)
        prune()
    }

    fun absent(
        audiobookId: String,
        readOrder: Long,
    ) {
        books[audiobookId] = maxOf(books[audiobookId] ?: 0L, readOrder)
        prune()
    }

    fun bulkAbsence(
        present: Set<String>,
        readOrder: Long,
    ) {
        if ((active.firstOrNull() ?: Long.MAX_VALUE) < readOrder) {
            bulk.add(BulkAbsence(readOrder, present.toSet()))
        }
        prune()
    }

    fun rejects(
        audiobookId: String,
        readOrder: Long,
    ): Boolean =
        (books[audiobookId] ?: 0L) > readOrder ||
            bulk.any { it.readOrder > readOrder && audiobookId !in it.present }

    private fun prune() {
        val oldest = active.firstOrNull() ?: Long.MAX_VALUE
        books.entries.removeAll { it.value <= oldest }
        bulk.removeAll { it.readOrder <= oldest }
    }
}
