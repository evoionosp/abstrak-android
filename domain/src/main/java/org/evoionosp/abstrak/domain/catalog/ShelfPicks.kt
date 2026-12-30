package org.evoionosp.abstrak.domain.catalog
import java.time.LocalDate
import kotlin.random.Random
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook

/**
 * Picks Home's Recently Added and Discover shelves from [libraryId]'s books, as Audiobookshelf picks its own. Discover
 * holds only the books [started] doesn't, those not started or finished, and is seeded with [day] and the library, so it
 * stays the same all day: at every launch, and from the splash's snapshot to the frames after it.
 */
data class ShelfPicks(
    val libraryId: String,
    val day: LocalDate,
    val started: Set<String>,
) {
    /** The books with audio, the newest added first; those added at a time the device doesn't know come last. */
    fun recentlyAdded(books: List<Audiobook>): List<Audiobook> =
        books
            .filter { it.hasAudio }
            .sortedWith(compareByDescending(nullsFirst()) { it.addedAtMillis })
            .take(SHELF_SIZE)

    /** The day's pick of the books with audio not started or finished: fewer than a shelf when there are fewer, or none. */
    fun discover(books: List<Audiobook>): List<Audiobook> =
        books
            .filter { it.hasAudio }
            .sortedBy { it.id }
            .shuffled(Random(31L * libraryId.hashCode() + day.toEpochDay()))
            .filter { it.id !in started }
            .take(SHELF_SIZE)

    companion object {
        const val SHELF_SIZE = 12
    }
}
