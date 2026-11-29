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
import org.evoionosp.abstrak.presentation.ui.message.SnackbarAction
import org.evoionosp.abstrak.presentation.ui.message.SnackbarMessage
import org.evoionosp.abstrak.presentation.ui.message.UiText

/** A book's bookmarks, with the one whose rename dialog is open. */
data class BookmarkListState(
    val bookmarks: List<Bookmark> = emptyList(),
    val toRename: Bookmark? = null,
)

/**
 * What a screen listing a book's bookmarks does with them, the same in Now Playing and on Book
 * Details: renaming through a dialog, deleting with Undo, and the snackbars those show, which
 * [ShowBookmarkMessages] puts in the bookmarks sheet while it's open. Works in [scope], a view
 * model's, except an Undo, which runs in [undoScope] (the app's) so it still works after the screen
 * that offered it is gone.
 */
class BookmarkListController(
    private val interactions: BookmarkInteractions,
    private val scope: CoroutineScope,
    private val undoScope: CoroutineScope = scope,
) {
    private val renaming = MutableStateFlow<Bookmark?>(null)
    private val feedback = MutableSharedFlow<SnackbarMessage>(extraBufferCapacity = 8)

    /**
     * What the bookmark changes say ("Bookmark deleted · Undo"), for [ShowBookmarkMessages]. A
     * message no one is showing then is dropped rather than shown later, out of context.
     */
    val messages: Flow<SnackbarMessage> = feedback.asSharedFlow()

    /** [bookmarks] with the one being renamed, while it's still one of them: one deleted meanwhile has nothing to rename. */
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
        scope.launch { reportingFailure { interactions.rename(bookmark, title) } }
    }

    /** Deletes [bookmark], with Undo on the snackbar. */
    fun delete(bookmark: Bookmark) {
        scope.launch {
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

    /** Runs a local bookmark change, saying so if the device couldn't store it rather than crashing; true when it went through. */
    private suspend fun reportingFailure(change: suspend () -> Unit): Boolean =
        try {
            change()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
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
}
