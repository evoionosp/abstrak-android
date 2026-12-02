package org.evoionosp.abstrak.presentation.downloads
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import javax.inject.Named
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.download.model.DownloadedBook
import org.evoionosp.abstrak.domain.download.usecase.DeleteBookDownloadUseCase
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.ui.download.DownloadedBooksSnapshot
import org.evoionosp.abstrak.presentation.ui.message.ShownErrors
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.evoionosp.abstrak.presentation.ui.message.UiText
import timber.log.Timber

@HiltViewModel
class DownloadsViewModel
    @Inject
    constructor(
        downloadedBooks: DownloadedBooksSnapshot,
        private val deleteBookDownload: DeleteBookDownloadUseCase,
        @param:Named("default") private val defaultDispatcher: CoroutineDispatcher,
        private val snackbar: SnackbarController,
    ) : ViewModel() {
        private val books = downloadedBooks.books.filterNotNull()
        private val selectedIds = MutableStateFlow<Set<String>>(emptySet())
        private val pendingDeleteIds = MutableStateFlow<Set<String>>(emptySet())

        /** Starts from the app's copy of the downloads, so the tab's first frame lists them; not loaded until it's read. */
        val uiState: StateFlow<DownloadsUiState> =
            combine(books, selectedIds, pendingDeleteIds, ::downloadsUiState)
                .flowOn(defaultDispatcher)
                .stateIn(
                    viewModelScope,
                    SharingStarted.WhileSubscribed(5_000),
                    downloadedBooks.books.value?.let { downloadsUiState(it, emptySet(), emptySet()) }
                        ?: DownloadsUiState(),
                )

        init {
            viewModelScope.launch {
                combine(selectedIds, pendingDeleteIds) { selected, pending ->
                    selected.isNotEmpty() || pending.isNotEmpty()
                }.distinctUntilChanged()
                    .collectLatest { holdsBooks ->
                        if (holdsBooks) books.collect(::forgetUnlistedBooks)
                    }
            }
        }

        fun toggleSelection(audiobookId: String) {
            val selected = uiState.value.selectedIds
            selectedIds.value = if (audiobookId in selected) selected - audiobookId else selected + audiobookId
        }

        fun selectAll() {
            selectedIds.value = uiState.value.books.mapTo(HashSet()) { it.audiobook.id }
        }

        fun clearSelection() {
            selectedIds.value = emptySet()
        }

        fun requestDelete(audiobookId: String) {
            pendingDeleteIds.value = setOf(audiobookId)
        }

        fun requestDeleteSelected() {
            pendingDeleteIds.value = uiState.value.selectedIds
        }

        fun dismissDelete() {
            pendingDeleteIds.value = emptySet()
        }

        fun confirmDelete() {
            val listedIds = uiState.value.books.mapTo(HashSet()) { it.audiobook.id }
            val ids = pendingDeleteIds.value intersect listedIds
            pendingDeleteIds.value = emptySet()
            if (ids.isEmpty()) return
            selectedIds.update { it - ids }
            viewModelScope.launch {
                val deletions =
                    ids.map { id ->
                        async {
                            try {
                                deleteBookDownload(id)
                                true
                            } catch (cancellation: CancellationException) {
                                throw cancellation
                            } catch (exception: Exception) {
                                Timber.w(exception, "Deleting the download of %s failed", id)
                                false
                            }
                        }
                    }
                val succeeded = deletions.awaitAll().count { it }
                val failed = ids.size - succeeded
                // one message: a second one right after would replace the first before it could be read
                when {
                    failed == 0 -> {
                        snackbar.success(UiText.Plural(R.plurals.downloads_deleted, succeeded))
                    }

                    succeeded == 0 -> {
                        ShownErrors.error("DELETE_FAILED", "Downloads")
                        snackbar.error(UiText.Plural(R.plurals.downloads_delete_failed, failed))
                    }

                    else -> {
                        ShownErrors.error("DELETE_PARTLY_FAILED", "Downloads")
                        snackbar.error(
                            UiText.Resource(
                                R.string.downloads_delete_partly_failed,
                                listOf(
                                    UiText.Plural(R.plurals.downloads_delete_failed, failed),
                                    UiText.Plural(R.plurals.downloads_deleted, succeeded),
                                ),
                            ),
                        )
                    }
                }
            }
        }

        private fun forgetUnlistedBooks(books: List<DownloadedBook>) {
            val listedIds = books.mapTo(HashSet()) { it.audiobook.id }
            selectedIds.update { it intersect listedIds }
            pendingDeleteIds.update { it intersect listedIds }
        }
    }
