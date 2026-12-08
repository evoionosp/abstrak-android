package org.evoionosp.abstrak.domain.catalog
import java.time.LocalDate
import org.evoionosp.abstrak.domain.testing.testAudiobook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShelfPicksTest {
    private val day = LocalDate.of(2026, 12, 1)
    private val library = (1..30).map { book("book-$it", addedAt = it * 1_000L) }

    @Test
    fun `Recently Added is the books with audio, the newest added first, a shelf's worth`() {
        val newestEbook = book("ebook", addedAt = 99_000L, hasAudio = false)
        val picked = ShelfPicks("lib-1", day, emptySet()).recentlyAdded(library.shuffled() + newestEbook)
        assertEquals((30 downTo 19).map { "book-$it" }, picked.map { it.id })
    }

    @Test
    fun `books added at a time the device doesn't know come last in Recently Added`() {
        val unknown = listOf(book("synced-before"), book("also-before"))
        val picked = ShelfPicks("lib-1", day, emptySet()).recentlyAdded(unknown + library.take(3))
        assertEquals(listOf("book-3", "book-2", "book-1", "synced-before", "also-before"), picked.map { it.id })
    }

    @Test
    fun `Discover leaves out the books started or finished`() {
        val started = library.take(10).map { it.id }.toSet()
        val picked = ShelfPicks("lib-1", day, started).discover(library)
        assertEquals(ShelfPicks.SHELF_SIZE, picked.size)
        assertTrue(picked.none { it.id in started })
    }

    @Test
    fun `Discover is the same all day for the library, whatever order the books come in`() {
        val picks = ShelfPicks("lib-1", day, emptySet())
        assertEquals(picks.discover(library), ShelfPicks("lib-1", day, emptySet()).discover(library.shuffled()))
        assertEquals(picks.discover(library), picks.discover(library.reversed()))
    }

    @Test
    fun `Discover changes the next day, and differs between libraries`() {
        val today = ShelfPicks("lib-1", day, emptySet()).discover(library)
        assertNotEquals(today, ShelfPicks("lib-1", day.plusDays(1), emptySet()).discover(library))
        assertNotEquals(today, ShelfPicks("lib-2", day, emptySet()).discover(library))
    }

    @Test
    fun `short of books not started, Discover holds only those, in the day's order`() {
        val books = library.take(ShelfPicks.SHELF_SIZE)
        val dayOrder = ShelfPicks("lib-1", day, emptySet()).discover(books)
        val started = books.take(8).map { it.id }.toSet()
        assertEquals(dayOrder.filter { it.id !in started }, ShelfPicks("lib-1", day, started).discover(books))
    }

    @Test
    fun `with every book started or finished, Discover is empty`() {
        val started = library.map { it.id }.toSet()
        assertEquals(emptyList<String>(), ShelfPicks("lib-1", day, started).discover(library).map { it.id })
    }

    @Test
    fun `a book started during the day leaves Discover without moving the others`() {
        val morning = ShelfPicks("lib-1", day, emptySet()).discover(library)
        val evening = ShelfPicks("lib-1", day, setOf(morning[3].id)).discover(library)
        assertEquals(morning - morning[3], evening.take(ShelfPicks.SHELF_SIZE - 1))
    }

    @Test
    fun `books without audio are never on Discover`() {
        val ebooks = (1..20).map { book("ebook-$it", hasAudio = false) }
        val picked = ShelfPicks("lib-1", day, emptySet()).discover(ebooks + library.take(3))
        assertEquals(setOf("book-1", "book-2", "book-3"), picked.map { it.id }.toSet())
    }

    private fun book(
        id: String,
        addedAt: Long? = null,
        hasAudio: Boolean = true,
    ) = testAudiobook(id).copy(addedAtMillis = addedAt, hasAudio = hasAudio)
}
