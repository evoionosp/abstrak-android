package org.evoionosp.abstrak.presentation.ui.download
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import org.evoionosp.abstrak.domain.download.model.DownloadedBook
import org.evoionosp.abstrak.domain.download.usecase.ObserveDownloadedBooksUseCase

/**
 * The downloaded books, read from the device once for the whole app and kept in memory: the splash waits for them,
 * through what can play offline, so the Downloads tab and the storage page draw them on their first frame.
 */
@Singleton
class DownloadedBooksSnapshot
    @Inject
    constructor(
        observeDownloadedBooks: ObserveDownloadedBooksUseCase,
        @Named("application_scope") scope: CoroutineScope,
    ) {
        /** Null until read. */
        val books: StateFlow<List<DownloadedBook>?> =
            observeDownloadedBooks().stateIn(scope, SharingStarted.Eagerly, initialValue = null)
    }
