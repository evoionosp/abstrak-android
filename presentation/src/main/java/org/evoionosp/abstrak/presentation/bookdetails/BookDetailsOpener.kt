package org.evoionosp.abstrak.presentation.bookdetails
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalDensity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withTimeoutOrNull
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.presentation.ui.action.InFlightActions
import org.evoionosp.abstrak.presentation.ui.event.ObserveAsEvents
import timber.log.Timber

/** How long a book waits for the device before its page opens anyway, on what was read by then. */
internal const val BOOK_OPEN_BUDGET_MILLIS = 300L

/**
 * Opens Book Details on a book once the device has answered for it ([BookDetailsReadiness]), so the page's first
 * frame is the book itself, or after [BOOK_OPEN_BUDGET_MILLIS] on a slow device. One book at a time: a tap while one
 * opens does nothing, as a tap during a page transition.
 */
@HiltViewModel
class BookDetailsOpener
    @Inject
    constructor(
        private val readiness: BookDetailsReadiness,
    ) : ViewModel() {
        private val actions = InFlightActions<Work>(viewModelScope)
        private val _ready = MutableSharedFlow<Audiobook>(extraBufferCapacity = 1)

        /** A book whose page opens now. Said only to whoever listens then: a tap means nothing once nobody shows it. */
        val ready: Flow<Audiobook> = _ready.asSharedFlow()

        /** [coverPx]: the size of the page's cover in this window. */
        fun open(
            book: Audiobook,
            coverPx: Int,
        ) {
            actions.launch(Work.OPEN) {
                try {
                    withTimeoutOrNull(BOOK_OPEN_BUDGET_MILLIS) { readiness.prepare(book, coverPx) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // the page reads the device itself, and says what it can't show
                    Timber.w(e, "Reading book %s ahead of its page failed", book.id)
                }
                _ready.emit(book)
            }
        }

        private enum class Work {
            OPEN,
        }
    }

/** Opens Book Details on a book as [BookDetailsOpener] does: [navigate] opens the page once it can draw the book. */
@Composable
internal fun rememberBookDetailsOpener(
    opener: BookDetailsOpener = hiltViewModel(),
    navigate: (Audiobook) -> Unit,
): (Audiobook) -> Unit {
    val coverPx = with(LocalDensity.current) { BookDetailsDefaults.coverSize().roundToPx() }
    val onReady by rememberUpdatedState(navigate)
    ObserveAsEvents(opener.ready) { onReady(it) }
    return remember(opener, coverPx) { { book -> opener.open(book, coverPx) } }
}
