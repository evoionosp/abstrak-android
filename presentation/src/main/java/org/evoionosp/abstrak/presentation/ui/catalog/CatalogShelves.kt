package org.evoionosp.abstrak.presentation.ui.catalog
import org.evoionosp.abstrak.domain.catalog.model.HomeShelves
import org.evoionosp.abstrak.domain.catalog.model.ShelvesContent
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.SyncStatus
import org.evoionosp.abstrak.presentation.ui.model.AudiobookUiModel
import org.evoionosp.abstrak.presentation.ui.model.LibraryUiModel
import org.evoionosp.abstrak.presentation.ui.model.toUiModel
import org.evoionosp.abstrak.presentation.ui.state.ScreenState
import org.evoionosp.abstrak.presentation.ui.sync.SyncIndicator

/** [HomeShelves] as Home and the Library tab draw them, for the sign-in [signInKey]. */
data class CatalogShelves(
    val signInKey: String,
    val libraries: List<LibraryUiModel>,
    val selectedLibraryId: String?,
    val selectedLibraryName: String?,
    val syncIndicator: SyncIndicator,
    val content: ScreenState<LibraryShelves>,
) {
    /** With no library on the device, why none can load now; null while one can, or one is there. */
    val loadError: CatalogError?
        get() = (content as? ScreenState.Error)?.reason?.takeIf { libraries.isEmpty() }
}

/** A library's books, and the shelves made from them. */
data class LibraryShelves(
    /** The books with audio as the Library tab shows them, and below the ones without. */
    val audiobooks: List<BookGroupUiModel>,
    val ebooks: List<BookGroupUiModel>,
    val continueListening: List<AudiobookUiModel>,
    val recentlyAdded: List<AudiobookUiModel>,
    val discover: List<AudiobookUiModel>,
    /** Every book of the library, those not shown included, as for the authors and the hours. */
    val bookCount: Int,
    val authorCount: Int,
    val durationHours: Double,
)

/** Books shown together: a series', in its order, or all those outside any while [series] is null. */
data class BookGroupUiModel(
    val series: String?,
    val books: List<AudiobookUiModel>,
)

internal fun HomeShelves.toCatalogShelves(): CatalogShelves =
    CatalogShelves(
        signInKey = signInKey,
        libraries = libraries.map { it.toUiModel() },
        selectedLibraryId = library?.id,
        selectedLibraryName = library?.name,
        // with no library, the cloud speaks only of the library list's sync
        syncIndicator =
            if (library != null || syncStatus is SyncStatus.Syncing) {
                SyncIndicator.Known(syncStatus)
            } else {
                SyncIndicator.Unknown
            },
        content =
            when (val shelves = content) {
                ShelvesContent.Loading -> ScreenState.Loading
                ShelvesContent.Empty -> ScreenState.Empty
                is ShelvesContent.Unavailable -> ScreenState.Error(shelves.reason)
                is ShelvesContent.Books -> ScreenState.Content(libraryShelves(shelves))
            },
    )

internal fun libraryShelves(shelves: ShelvesContent.Books): LibraryShelves {
    val uiModels = shelves.books.map { it.toUiModel() }
    val byId = uiModels.associateBy { it.id }
    val groups =
        shelves.library.map { group ->
            BookGroupUiModel(group.series, group.books.map { byId.getValue(it.id) })
        }
    return LibraryShelves(
        audiobooks = groups.having { it.hasAudio },
        ebooks = groups.having { !it.hasAudio },
        continueListening = shelves.continueListening.map { it.toUiModel() },
        recentlyAdded = shelves.recentlyAdded.map { it.toUiModel() },
        discover = shelves.discover.map { it.toUiModel() },
        bookCount = uiModels.size,
        authorCount = uiModels.flatMap { it.authorNames }.distinct().size,
        durationHours = uiModels.sumOf { it.durationInSeconds ?: 0L } / SECONDS_PER_HOUR,
    )
}

private fun List<BookGroupUiModel>.having(condition: (AudiobookUiModel) -> Boolean): List<BookGroupUiModel> =
    map { it.copy(books = it.books.filter(condition)) }.filter { it.books.isNotEmpty() }

private const val SECONDS_PER_HOUR = 3600.0
