package org.evoionosp.abstrak.presentation.ui.chapter

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.icon.PlayingEqualizerIcon
import org.evoionosp.abstrak.presentation.designsystem.component.sheet.SheetNotice
import org.evoionosp.abstrak.presentation.designsystem.component.sheet.SurfaceBottomSheet
import org.evoionosp.abstrak.presentation.designsystem.component.snackbar.AbstrakSnackbar
import org.evoionosp.abstrak.presentation.ui.download.ChapterDownloadAction
import org.evoionosp.abstrak.presentation.ui.download.DownloadIconButton
import org.evoionosp.abstrak.presentation.ui.download.DownloadUiState

private val SheetHorizontalPadding = 24.dp

/**
 * [currentChapterIndex] is -1 for a book not started. The sheet shows its own snackbars, since the app's sit behind
 * it. Where the chapters can't play or download now, as offline,
 * [canPlay] or [canDownload] is false, and [notice] says why over the list.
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
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    notice: String? = null,
    canPlay: Boolean = true,
    canDownload: Boolean = true,
) {
    SurfaceBottomSheet(
        onDismiss = onDismiss,
        title = stringResource(R.string.chapters),
        contentPadding = PaddingValues(top = 16.dp, bottom = 24.dp),
        titlePadding = PaddingValues(horizontal = SheetHorizontalPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.Start,
    ) {
        notice?.let { SheetNotice(text = it, modifier = Modifier.padding(horizontal = SheetHorizontalPadding)) }
        if (chapters.isEmpty()) {
            Text(
                text = stringResource(R.string.chapters_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = SheetHorizontalPadding),
            )
        } else {
            Box(modifier = Modifier.fillMaxWidth()) {
                ChaptersList(
                    chapters = chapters,
                    currentChapterIndex = currentChapterIndex,
                    currentProgress =
                        chapterProgressLabel(
                            chapters,
                            currentChapterIndex,
                            positionSeconds,
                            totalSeconds,
                        ),
                    isPlaying = isPlaying,
                    chapterDownloads = chapterDownloads,
                    onChapterClick = onChapterClick,
                    onDownloadAction = onDownloadAction,
                    canPlay = canPlay,
                    canDownload = canDownload,
                )
                SnackbarHost(hostState = snackbarHostState, modifier = Modifier.align(Alignment.BottomCenter)) {
                    AbstrakSnackbar(it)
                }
            }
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
    canPlay: Boolean,
    canDownload: Boolean,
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
            contentType = { _, _ -> "chapter" },
        ) { index, chapter ->
            val isCurrent = index == currentChapterIndex
            ChapterRow(
                chapter = chapter,
                index = index,
                isCurrent = isCurrent,
                onPlay = { onChapterClick(chapter) },
                contentPadding = ChapterRowDefaults.contentPadding(horizontal = SheetHorizontalPadding),
                supporting = if (isCurrent) currentProgress else null,
                enabled = canPlay,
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
                            downloadEnabled = canDownload,
                        )
                    }
                },
            )
        }
    }
}

internal fun chapterListScrollTarget(
    currentIndex: Int,
    chapterCount: Int,
    fullyVisible: List<Int>,
): Int? {
    if (currentIndex !in 0 until chapterCount || currentIndex in fullyVisible) return null
    return (currentIndex - 1).coerceAtLeast(0)
}
