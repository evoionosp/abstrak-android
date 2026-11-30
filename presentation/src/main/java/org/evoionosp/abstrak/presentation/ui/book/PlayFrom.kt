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

class PlayFromConfirmation {
    private val pending = MutableStateFlow<PlayFrom?>(null)
    val target: StateFlow<PlayFrom?> = pending.asStateFlow()

    fun request(
        target: PlayFrom,
        placeSeconds: Double,
        go: (PlayFrom) -> Unit,
    ) {
        if (placeSeconds > 0) pending.value = target else go(target)
    }

    fun confirm(go: (PlayFrom) -> Unit) {
        val target = pending.value ?: return
        pending.value = null
        go(target)
    }

    fun dismiss() {
        pending.value = null
    }
}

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
