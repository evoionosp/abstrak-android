package org.evoionosp.abstrak.presentation.ui.book

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.bookmark.model.Bookmark
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.dialog.ConfirmDialog

/** A place in the book picked from its chapters or bookmarks, which would replace the listener's own. */
sealed interface PlayFrom {
    /** The book the place is in: a different book loaded meanwhile turns the place down. */
    val audiobookId: String
    val title: String
    val seconds: Double

    data class Chapter(
        override val audiobookId: String,
        val chapter: AudiobookChapter,
    ) : PlayFrom {
        override val title: String get() = chapter.title
        override val seconds: Double get() = chapter.startInSeconds.toDouble()
    }

    data class AtBookmark(
        val bookmark: Bookmark,
    ) : PlayFrom {
        override val audiobookId: String get() = bookmark.audiobookId
        override val title: String get() = bookmark.title
        override val seconds: Double get() = bookmark.timeSeconds
    }
}

/**
 * Asking before playback goes to a picked chapter or bookmark, the same in Now Playing and on Book
 * Details: it replaces the listener's place, so a book past its very start asks first.
 */
class PlayFromConfirmation {
    private val pending = MutableStateFlow<PlayFrom?>(null)

    /** The place waiting for the listener's answer, for [PlayFromDialog]. */
    val target: StateFlow<PlayFrom?> = pending.asStateFlow()

    /** Goes to [target] through [go], asking first when [placeSeconds], the listener's place, is past the start. */
    fun request(
        target: PlayFrom,
        placeSeconds: Double,
        go: (PlayFrom) -> Unit,
    ) {
        if (placeSeconds > 0) pending.value = target else go(target)
    }

    /** The listener said yes: goes to the place through [go]. */
    fun confirm(go: (PlayFrom) -> Unit) {
        val target = pending.value ?: return
        pending.value = null
        go(target)
    }

    fun dismiss() {
        pending.value = null
    }
}

/** "Play from “The Two Frogs”? Your current progress will be replaced, …" */
@Composable
fun PlayFromDialog(
    target: PlayFrom,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    ConfirmDialog(
        title = stringResource(R.string.play_from_title, target.title),
        message =
            stringResource(
                when (target) {
                    is PlayFrom.Chapter -> R.string.play_from_chapter_message
                    is PlayFrom.AtBookmark -> R.string.play_from_bookmark_message
                },
            ),
        confirmLabel = stringResource(R.string.play),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}
