package org.evoionosp.abstrak.presentation.ui.bookmark

import androidx.compose.material3.SnackbarDuration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.bookmark.model.Bookmark
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.snackbar.SnackbarType
import org.evoionosp.abstrak.presentation.ui.action.InFlightActions
import org.evoionosp.abstrak.presentation.ui.message.ShownErrors
import org.evoionosp.abstrak.presentation.ui.message.SnackbarAction
import org.evoionosp.abstrak.presentation.ui.message.SnackbarMessage
import org.evoionosp.abstrak.presentation.ui.message.UiText
import timber.log.Timber

data class BookmarkListState(
    val bookmarks: List<Bookmark> = emptyList(),
    val toRename: Bookmark? = null,
)

/** Works in [scope], a view model's, except an Undo, which runs in [undoScope] (the app's) to outlive the screen. */
class BookmarkListController(
    private val interactions: BookmarkInteractions,
    private val scope: CoroutineScope,
    private val undoScope: CoroutineScope = scope,
) {
    private val renaming = MutableStateFlow<Bookmark?>(null)
    private val feedback = MutableSharedFlow<SnackbarMessage>(extraBufferCapacity = 8)
    private val actions = InFlightActions<Change>(scope)

    /** Shown in the bookmarks sheet while it's open; one no one shows then is dropped, not shown later out of context. */
    val messages: Flow<SnackbarMessage> = feedback.asSharedFlow()

    /** [bookmarks] with the one being renamed, while it's still one of them. */
    fun withRenaming(bookmarks: Flow<List<Bookmark>>): Flow<BookmarkListState> =
        combine(bookmarks, renaming) { list, target ->
            BookmarkListState(list, target?.takeIf { it.timeSeconds in list.map(Bookmark::timeSeconds) })
        }

    /** Opens the rename dialog for [bookmark], or closes it for null. */
    fun requestRename(bookmark: Bookmark?) {
        renaming.value = bookmark
    }

    fun rename(
        bookmark: Bookmark,
        title: String,
    ) {
        renaming.value = null
        actions.launch(Change.Rename(bookmark.audiobookId, bookmark.timeSeconds)) {
            reportingFailure { interactions.rename(bookmark, title) }
        }
    }

    fun delete(bookmark: Bookmark) {
        actions.launch(Change.Delete(bookmark.audiobookId, bookmark.timeSeconds)) {
            if (!reportingFailure { interactions.delete(bookmark) }) return@launch
            show(
                SnackbarMessage(
                    text = UiText.Resource(R.string.bookmark_deleted),
                    duration = SnackbarDuration.Long,
                    action =
                        SnackbarAction(
                            UiText.Resource(R.string.bookmark_undo),
                        ) { undoScope.launch { reportingFailure { interactions.restore(bookmark) } } },
                ),
            )
        }
    }

    /** Runs a local bookmark change, saying so if the device couldn't store it; true when it went through. */
    private suspend fun reportingFailure(change: suspend () -> Unit): Boolean =
        try {
            change()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "A bookmark change wasn't saved")
            ShownErrors.error("NOT_SAVED", "Bookmark change")
            show(SnackbarMessage(UiText.Resource(R.string.bookmark_not_saved), SnackbarType.ERROR))
            false
        }

    /** Shows [message] where the bookmark messages go. */
    fun show(message: SnackbarMessage) {
        feedback.tryEmit(message)
    }

    /** Sends bookmark changes and reads ones made elsewhere; offline, the background sync takes over. */
    fun refresh() {
        scope.launch { interactions.refresh() }
    }

    /** A bookmark is known by its book and second, which a rename keeps. */
    private sealed interface Change {
        data class Rename(
            val audiobookId: String,
            val timeSeconds: Double,
        ) : Change

        data class Delete(
            val audiobookId: String,
            val timeSeconds: Double,
        ) : Change
    }
}
