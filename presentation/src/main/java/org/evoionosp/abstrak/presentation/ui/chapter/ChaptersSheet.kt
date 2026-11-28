package org.evoionosp.abstrak.presentation.ui.chapter

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.icon.PlayingEqualizerIcon
import org.evoionosp.abstrak.presentation.designsystem.component.sheet.SurfaceBottomSheet
import org.evoionosp.abstrak.presentation.ui.download.ChapterDownloadAction
import org.evoionosp.abstrak.presentation.ui.download.DownloadIconButton
import org.evoionosp.abstrak.presentation.ui.download.DownloadUiState

private val SheetHorizontalPadding = 24.dp

/**
 * The book's chapters, the same sheet in Now Playing and on Book Details: each chapter with its
 * download button, and the listener's own marked by the playing icon (moving while the book
 * plays) with how far into it they are. It opens scrolled to their chapter.
 *
 * @param currentChapterIndex the listener's chapter, or -1 for a book not started.
 * @param chapterDownloads each chapter's download state by index; a missing one offers a download.
 * @param onChapterClick what picking a chapter does: Now Playing goes there, Book Details plays from it.
 */
@Composable
fun ChaptersSheet(
    chapters: List<AudiobookChapter>,
    currentChapterIndex: Int,
    positionSeconds: Double,
    totalSeconds: Double,
    isPlaying: Boolean,
    chapterDownloads: List<DownloadUiState>,
    onChapterClick: (AudiobookChapter) -> Unit,
    onDownloadAction: (ChapterDownloadAction) -> Unit,
    onDismiss: () -> Unit,
) {
    SurfaceBottomSheet(
        onDismiss = onDismiss,
        title = stringResource(R.string.now_playing_chapters),
        contentPadding = PaddingValues(top = 16.dp, bottom = 24.dp),
        titlePadding = PaddingValues(horizontal = SheetHorizontalPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.Start,
    ) {
        if (chapters.isEmpty()) {
            Text(
                text = stringResource(R.string.now_playing_chapters_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = SheetHorizontalPadding),
            )
        } else {
            ChaptersList(
                chapters = chapters,
                currentChapterIndex = currentChapterIndex,
                currentProgress = chapterProgressLabel(chapters, currentChapterIndex, positionSeconds, totalSeconds),
                isPlaying = isPlaying,
                chapterDownloads = chapterDownloads,
                onChapterClick = onChapterClick,
                onDownloadAction = onDownloadAction,
            )
        }
    }
}

@Composable
private fun ChaptersList(
    chapters: List<AudiobookChapter>,
    currentChapterIndex: Int,
    currentProgress: String?,
    isPlaying: Boolean,
    chapterDownloads: List<DownloadUiState>,
    onChapterClick: (AudiobookChapter) -> Unit,
    onDownloadAction: (ChapterDownloadAction) -> Unit,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(listState) {
        val layout = snapshotFlow { listState.layoutInfo }.first { it.visibleItemsInfo.isNotEmpty() }
        val fullyVisible =
            layout.visibleItemsInfo
                .filter { it.offset >= layout.viewportStartOffset && it.offset + it.size <= layout.viewportEndOffset }
                .map { it.index }
        chapterListScrollTarget(currentChapterIndex, chapters.size, fullyVisible)?.let { listState.scrollToItem(it) }
    }
    LazyColumn(
        state = listState,
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 320.dp, max = 500.dp),
    ) {
        itemsIndexed(
            items = chapters,
            key = { index, _ -> index },
            contentType = { _, _ -> "chapter" },
        ) { index, chapter ->
            val isCurrent = index == currentChapterIndex
            ChapterRow(
                chapter = chapter,
                isCurrent = isCurrent,
                onPlay = { onChapterClick(chapter) },
                contentPadding = ChapterRowDefaults.contentPadding(horizontal = SheetHorizontalPadding),
                supporting = if (isCurrent) currentProgress else null,
                trailing = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (isCurrent) {
                            PlayingEqualizerIcon(isAnimating = isPlaying)
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        DownloadIconButton(
                            state = chapterDownloads.getOrElse(index) { DownloadUiState() },
                            onDownload = { onDownloadAction(ChapterDownloadAction.Download(index)) },
                            onCancel = { onDownloadAction(ChapterDownloadAction.Cancel(index)) },
                            onDelete = { onDownloadAction(ChapterDownloadAction.Delete(index)) },
                        )
                    }
                },
            )
        }
    }
}

/**
 * Where the chapter list scrolls to as it opens: the chapter before the listener's own on top,
 * unless theirs is already fully in view.
 */
internal fun chapterListScrollTarget(
    currentIndex: Int,
    chapterCount: Int,
    fullyVisible: List<Int>,
): Int? {
    if (currentIndex !in 0 until chapterCount || currentIndex in fullyVisible) return null
    return (currentIndex - 1).coerceAtLeast(0)
}
