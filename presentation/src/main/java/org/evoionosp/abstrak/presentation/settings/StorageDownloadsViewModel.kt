package org.evoionosp.abstrak.presentation.settings
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.download.model.DownloadedBook
import org.evoionosp.abstrak.domain.download.model.StorageUsage
import org.evoionosp.abstrak.domain.download.usecase.DeleteAllDownloadsUseCase
import org.evoionosp.abstrak.domain.download.usecase.GetStorageUsageUseCase
import org.evoionosp.abstrak.domain.settings.AppSettings
import org.evoionosp.abstrak.domain.settings.AppSettingsStore
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.ui.action.InFlightActions
import org.evoionosp.abstrak.presentation.ui.download.DownloadedBooksSnapshot
import org.evoionosp.abstrak.presentation.ui.message.ShownErrors
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.evoionosp.abstrak.presentation.ui.settings.AppSettingsSnapshot
import timber.log.Timber

data class StorageDownloadsUiState(
    val isLoaded: Boolean = false,
    val downloadWifiOnly: Boolean = false,
    val autoDeleteFinishedDownloads: Boolean = false,
    val downloadedBookTitles: List<String?> = emptyList(),
    /** What the downloaded books take by their records, known with them. */
    val downloadedBytes: Long = 0L,
    /** Null until measured on the device. */
    val storage: StorageUsage? = null,
    val isClearing: Boolean = false,
    val showClearAllDialog: Boolean = false,
) {
    val hasDownloads: Boolean get() = downloadedBookTitles.isNotEmpty()

    /** What deleting every download frees. */
    val clearAllBytes: Long get() = storage?.downloadsBytes ?: downloadedBytes
}

@HiltViewModel
class StorageDownloadsViewModel
    @Inject
    constructor(
        private val appSettingsStore: AppSettingsStore,
        private val deleteAllDownloads: DeleteAllDownloadsUseCase,
        settingsSnapshot: AppSettingsSnapshot,
        downloadedBooks: DownloadedBooksSnapshot,
        getStorageUsage: GetStorageUsageUseCase,
        private val snackbar: SnackbarController,
    ) : ViewModel() {
        private val actions = InFlightActions<Work>(viewModelScope)
        private val showClearAllDialog = MutableStateFlow(false)

        // kept through a stop, so coming back shows the last figures while they're measured again
        private val storage: StateFlow<StorageUsage?> =
            getStorageUsage().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

        /**
         * Starts from the app's copies of the settings and the downloads, so the page's first frame draws them, with the
         * storage figures to come.
         */
        val uiState: StateFlow<StorageDownloadsUiState> =
            combine(
                settingsSnapshot.settings.filterNotNull(),
                downloadedBooks.books.filterNotNull(),
                storage,
                actions.running,
                showClearAllDialog,
            ) { settings, books, usage, running, showDialog ->
                storageDownloadsUiState(settings, books, usage, Work.CLEAR_ALL in running, showDialog)
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = initialState(settingsSnapshot.settings.value, downloadedBooks.books.value),
            )

        fun onDownloadWifiOnlyChange(enabled: Boolean) {
            viewModelScope.launch {
                appSettingsStore.setDownloadWifiOnly(enabled)
            }
        }

        fun onAutoDeleteFinishedDownloadsChange(enabled: Boolean) {
            viewModelScope.launch {
                appSettingsStore.setAutoDeleteFinishedDownloads(enabled)
            }
        }

        fun requestClearAll() {
            if (uiState.value.hasDownloads) {
                showClearAllDialog.value = true
            }
        }

        fun dismissClearAll() {
            if (Work.CLEAR_ALL !in actions.running.value) {
                showClearAllDialog.value = false
            }
        }

        fun confirmClearAll() {
            actions.launch(Work.CLEAR_ALL) {
                try {
                    deleteAllDownloads()
                    snackbar.success(R.string.storage_clear_all_done)
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (exception: Exception) {
                    Timber.w(exception, "Deleting all downloads failed")
                    ShownErrors.error("DELETE_FAILED", "Storage")
                    snackbar.error(R.string.storage_clear_all_failed)
                } finally {
                    showClearAllDialog.value = false
                }
            }
        }

        private enum class Work {
            CLEAR_ALL,
        }
    }

private fun initialState(
    settings: AppSettings?,
    books: List<DownloadedBook>?,
): StorageDownloadsUiState =
    if (settings != null && books != null) {
        storageDownloadsUiState(settings, books, usage = null, isClearing = false, showClearAllDialog = false)
    } else {
        StorageDownloadsUiState()
    }

internal fun storageDownloadsUiState(
    settings: AppSettings,
    books: List<DownloadedBook>,
    usage: StorageUsage?,
    isClearing: Boolean,
    showClearAllDialog: Boolean,
): StorageDownloadsUiState =
    StorageDownloadsUiState(
        isLoaded = true,
        downloadWifiOnly = settings.downloadWifiOnly,
        autoDeleteFinishedDownloads = settings.autoDeleteFinishedDownloads,
        downloadedBookTitles = books.map { it.audiobook.title },
        downloadedBytes = books.sumOf { it.summary.bytesDownloaded },
        storage = usage,
        isClearing = isClearing,
        showClearAllDialog = showClearAllDialog,
    )
