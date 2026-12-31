package org.evoionosp.abstrak.domain.catalog

import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.catalog.model.BookGroup
import org.evoionosp.abstrak.domain.catalog.model.LibrarySort
import org.evoionosp.abstrak.domain.catalog.model.LibraryView

/** The [books] of the library [libraryId], which come in title order, as the Library tab shows them. */
internal fun LibraryView.arrange(
    libraryId: String,
    books: List<Audiobook>,
    finished: Set<String>,
): List<BookGroup> {
    val shown = if (finishedHiddenIn == libraryId) books.filterNot { it.id in finished } else books
    val groups = if (groupBySeries) shown.bySeries() else listOf(BookGroup(series = null, sort.of(shown)))
    return groups.filter { it.books.isNotEmpty() }
}

/** Stable sorts, so equals stay in title order; one of unknown date counts as the oldest, one without an author last. */
private fun LibrarySort.of(books: List<Audiobook>): List<Audiobook> {
    val ascending =
        when (by) {
            LibrarySort.By.TITLE -> books
            LibrarySort.By.AUTHOR -> books.sortedWith(compareBy(nullsLast(String.CASE_INSENSITIVE_ORDER)) { it.author })
            LibrarySort.By.ADDED -> books.sortedBy { it.addedAtMillis ?: 0L }
            LibrarySort.By.UPDATED -> books.sortedBy { it.updatedAtMillis ?: 0L }
        }
    return if (isDescending) ascending.reversed() else ascending
}

/** Each series by name, a book in several of them in each, then the books outside any. */
private fun List<Audiobook>.bySeries(): List<BookGroup> {
    val placed = flatMap { book -> seriesPlaces(book.series).distinctBy { it.series }.map { place -> place to book } }
    val series =
        placed
            .groupBy { (place, _) -> place.series }
            .map { (name, books) ->
                BookGroup(name, books.sortedWith(compareBy(nullsLast()) { it.first.number }).map { it.second })
            }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.series.orEmpty() })
    return series + BookGroup(series = null, filter { seriesPlaces(it.series).isEmpty() })
}

internal data class SeriesPlace(
    val series: String,
    /** The book's number in it, "2.5" included, and the first of "1-3"; null without one. */
    val number: Double?,
)

/**
 * A book's series as the catalog has them, joined by the server: "Discworld #4, Death #1". A comma parts two series
 * only after a number, as a series' own name can have one.
 */
internal fun seriesPlaces(joined: String?): List<SeriesPlace> {
    val line = joined?.trim().orEmpty()
    val numbered = NUMBERED_SERIES.findAll(line).toList()
    val last = line.drop(numbered.lastOrNull()?.range?.let { it.last + 1 } ?: 0)
    return numbered.map { SeriesPlace(it.groupValues[1], NUMBER.find(it.groupValues[2])?.value?.toDouble()) } +
        listOfNotNull(last.takeIf { it.isNotEmpty() }?.let { SeriesPlace(it, number = null) })
}

// without \G, which Android matches only at the start of the line here, unlike the JVM the tests run on
private val NUMBERED_SERIES = Regex("""(.+?)\s+#([^\s,]+)(?:,\s+|$)""")
private val NUMBER = Regex("""\d+(\.\d+)?""")
