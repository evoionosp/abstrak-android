package org.evoionosp.abstrak.presentation.ui.catalog

import org.evoionosp.abstrak.domain.catalog.model.LibrarySort

/** A change of how the Library tab shows its books, from its options sheet. */
sealed interface LibraryViewAction {
    data class ShowAsList(
        val enabled: Boolean,
    ) : LibraryViewAction

    data class HideFinished(
        val enabled: Boolean,
    ) : LibraryViewAction

    data class GroupBySeries(
        val enabled: Boolean,
    ) : LibraryViewAction

    /** Sorts by it, or turns the order around when it's sorted by it already. */
    data class SortBy(
        val by: LibrarySort.By,
    ) : LibraryViewAction
}
