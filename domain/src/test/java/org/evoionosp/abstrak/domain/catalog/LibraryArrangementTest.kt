package org.evoionosp.abstrak.domain.catalog

import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.catalog.model.BookGroup
import org.evoionosp.abstrak.domain.catalog.model.LibrarySort
import org.evoionosp.abstrak.domain.catalog.model.LibrarySort.By
import org.evoionosp.abstrak.domain.catalog.model.LibraryView
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryArrangementTest {
    /** In title order, as the catalog gives them. */
    private val books =
        listOf(
            book("emma", "jane Austen", added = 30L, updated = 1L),
            book("gods", "Terry Pratchett", added = 10L, updated = 3L),
            book("persuasion", "Jane Austen", added = 20L, updated = null),
        )

    @Test
    fun `it starts in title order, with every book`() {
        assertEquals(listOf(BookGroup(null, books)), LibraryView().arrange("lib-1", books, finished = setOf("emma")))
    }

    @Test
    fun `each sort goes both ways, books alike staying in title order`() {
        fun sorted(
            by: By,
            isDescending: Boolean = false,
        ) = shown(LibraryView(sort = LibrarySort(by, isDescending)))
        assertEquals(listOf("persuasion", "gods", "emma"), sorted(By.TITLE, isDescending = true))
        assertEquals(listOf("emma", "persuasion", "gods"), sorted(By.AUTHOR))
        assertEquals(listOf("gods", "persuasion", "emma"), sorted(By.AUTHOR, isDescending = true))
        assertEquals(listOf("gods", "persuasion", "emma"), sorted(By.ADDED))
        assertEquals(listOf("emma", "persuasion", "gods"), sorted(By.ADDED, isDescending = true))
        // a book of unknown date counts as the oldest
        assertEquals(listOf("persuasion", "emma", "gods"), sorted(By.UPDATED))
    }

    @Test
    fun `by author, the books without one come after all the others`() {
        val books = listOf(book("beowulf", author = null), book("emma", "Jane Austen"), book("war", "Émile Zola"))
        val sorted = LibraryView(sort = LibrarySort(By.AUTHOR)).arrange("lib-1", books, finished = emptySet())
        assertEquals(listOf("emma", "war", "beowulf"), sorted.single().books.map { it.id })
    }

    @Test
    fun `choosing what it's sorted by turns the order around, and anything else starts ascending`() {
        val byTitle = LibrarySort()
        assertEquals(LibrarySort(By.TITLE, isDescending = true), byTitle.choosing(By.TITLE))
        assertEquals(byTitle, byTitle.choosing(By.TITLE).choosing(By.TITLE))
        assertEquals(LibrarySort(By.ADDED), LibrarySort(By.TITLE, isDescending = true).choosing(By.ADDED))
    }

    @Test
    fun `finished books are hidden in the library they were hidden in, and no other`() {
        val hidden = LibraryView(finishedHiddenIn = "lib-1")
        assertEquals(listOf("emma"), shown(hidden, finished = setOf("gods", "persuasion")))
        assertEquals(3, shown(hidden, finished = setOf("gods"), libraryId = "lib-2").size)
        assertEquals(emptyList<BookGroup>(), hidden.arrange("lib-1", books, books.map { it.id }.toSet()))
    }

    @Test
    fun `series go by name with their books in order, whatever the sort, and the books outside any come last`() {
        val inSeries =
            listOf(
                book("alone", series = ""),
                book("mort", series = "Discworld #4, Death #1"),
                book("novella", series = "discworld Shorts #2.5"),
                book("omnibus", series = "Discworld #1-3"),
                book("reaper", series = "Discworld #11, Death #2"),
                book("unnumbered", series = "Discworld"),
            )
        val view = LibraryView(groupBySeries = true, sort = LibrarySort(By.TITLE, isDescending = true))
        assertEquals(
            listOf(
                "Death" to listOf("mort", "reaper"),
                "Discworld" to listOf("omnibus", "mort", "reaper", "unnumbered"),
                "discworld Shorts" to listOf("novella"),
                null to listOf("alone"),
            ),
            view.arrange("lib-1", inSeries, emptySet()).map { group -> group.series to group.books.map { it.id } },
        )
        // a series all finished is gone too
        val unfinished = view.copy(finishedHiddenIn = "lib-1").arrange("lib-1", inSeries, setOf("novella", "alone"))
        assertEquals(listOf("Death", "Discworld"), unfinished.map { it.series })
    }

    @Test
    fun `a book in two series of one name is under it once`() {
        val books = listOf(book("mort", series = "Discworld #4, Discworld #5"))
        val groups = LibraryView(groupBySeries = true).arrange("lib-1", books, emptySet())
        assertEquals(listOf(BookGroup("Discworld", books)), groups)
    }

    @Test
    fun `the server's line of series is read name by name`() {
        assertEquals(listOf(SeriesPlace("Discworld", 4.0), SeriesPlace("Death", 1.0)), seriesPlaces("Discworld #4, Death #1"))
        assertEquals(listOf(SeriesPlace("Discworld", 4.0), SeriesPlace("Death", null)), seriesPlaces("Discworld #4, Death"))
        // a name can have a comma, or a number sign, of its own
        assertEquals(listOf(SeriesPlace("Hello, Goodbye", 2.0)), seriesPlaces("Hello, Goodbye #2"))
        assertEquals(listOf(SeriesPlace("The #1 Agency", 3.0)), seriesPlaces("The #1 Agency #3"))
        assertEquals(listOf(SeriesPlace("Saga", null)), seriesPlaces("Saga #zero"))
        assertEquals(emptyList<SeriesPlace>(), seriesPlaces(" "))
        assertEquals(emptyList<SeriesPlace>(), seriesPlaces(null))
    }

    private fun shown(
        view: LibraryView,
        finished: Set<String> = emptySet(),
        libraryId: String = "lib-1",
    ) = view
        .arrange(libraryId, books, finished)
        .single()
        .books
        .map { it.id }

    private fun book(
        id: String,
        author: String? = "Author",
        series: String? = null,
        added: Long? = null,
        updated: Long? = null,
    ) = Audiobook(id, "lib-1", id, author, "", series, null, addedAtMillis = added, updatedAtMillis = updated)
}
