package org.evoionosp.abstrak.domain.catalog.model

/** How the user has the Library tab show a library's books. */
data class LibraryView(
    val asList: Boolean = false,
    /** The library whose finished books are hidden: switching library shows them again. */
    val finishedHiddenIn: String? = null,
    val groupBySeries: Boolean = false,
    /** Not used with [groupBySeries]: series go by name, and their books in the series' order. */
    val sort: LibrarySort = LibrarySort(),
)

data class LibrarySort(
    val by: By = By.TITLE,
    val isDescending: Boolean = false,
) {
    enum class By {
        TITLE,
        AUTHOR,

        /** When the book came to the server's library. */
        ADDED,

        /** When the server last changed the book. */
        UPDATED,
    }

    /** What it's sorted by already turns around; anything else starts ascending. */
    fun choosing(by: By): LibrarySort = if (by == this.by) copy(isDescending = !isDescending) else LibrarySort(by)
}
