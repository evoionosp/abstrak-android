package org.evoionosp.abstrak.presentation.home
import org.evoionosp.abstrak.domain.catalog.model.LibraryView
import org.evoionosp.abstrak.domain.stats.model.ListeningHistory
import org.evoionosp.abstrak.presentation.ui.catalog.LibraryShelves
import org.evoionosp.abstrak.presentation.ui.model.LibraryUiModel
import org.evoionosp.abstrak.presentation.ui.state.ScreenState
import org.evoionosp.abstrak.presentation.ui.sync.SyncIndicator

/** Home's and the Library tab's state. Until the device's catalog is read it's Loading, with no cloud drawn. */
data class HomeUiState(
    val username: String = "",
    val libraries: List<LibraryUiModel> = emptyList(),
    val selectedLibraryId: String? = null,
    val selectedLibraryName: String? = null,
    val syncIndicator: SyncIndicator = SyncIndicator.Unknown,
    val content: ScreenState<LibraryShelves> = ScreenState.Loading,
    /** Null while the device has none of the server's. */
    val listening: ListeningHistory? = null,
    val libraryView: LibraryView = LibraryView(),
    val isOfflineMode: Boolean = false,
    val isRefreshing: Boolean = false,
) {
    val isHidingFinished: Boolean
        get() = selectedLibraryId != null && libraryView.finishedHiddenIn == selectedLibraryId
}
