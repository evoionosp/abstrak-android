package org.evoionosp.abstrak.domain.catalog.model
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.library.model.AudiobookLibrary
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.SyncStatus

/** What Home and the Library tab show, from the device alone, for the sign-in [signInKey]. */
data class HomeShelves(
    val signInKey: String,
    val libraries: List<AudiobookLibrary>,
    /** The selected library, else the first; null while the device has no library. */
    val library: AudiobookLibrary?,
    /** [library]'s sync; with no library on the device, whether the library list is syncing. */
    val syncStatus: SyncStatus,
    val content: ShelvesContent,
)

/** Whether there is something to show, and if not, why. */
sealed interface ShelvesContent {
    /** A first sync is running, or about to: nothing yet, and nothing that says it's empty. */
    data object Loading : ShelvesContent

    /** A finished sync found nothing: no audiobook library on the server, or no book in the library. */
    data object Empty : ShelvesContent

    /** Nothing on the device, and nothing can sync it now: offline, or its last sync failed. */
    data class Unavailable(
        val reason: CatalogError,
    ) : ShelvesContent

    data class Books(
        /** In title order. */
        val books: List<Audiobook>,
        val continueListening: List<Audiobook>,
        /** The newest books (`ShelfPicks.recentlyAdded`). */
        val recentlyAdded: List<Audiobook>,
        /** The day's pick of books not started (`ShelfPicks.discover`). */
        val discover: List<Audiobook>,
        /** [books] as the Library tab shows them ([LibraryView]). */
        val library: List<BookGroup>,
    ) : ShelvesContent
}

/** Books shown together: a series', in its order, or all those outside any while [series] is null. */
data class BookGroup(
    val series: String?,
    val books: List<Audiobook>,
)
