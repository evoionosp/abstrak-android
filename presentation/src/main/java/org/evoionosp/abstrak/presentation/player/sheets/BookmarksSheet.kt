package org.evoionosp.abstrak.presentation.player.sheets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.domain.bookmark.model.Bookmark
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.snackbar.AbstrakSnackbar
import org.evoionosp.abstrak.presentation.ui.bookmark.BookmarkRow
import org.evoionosp.abstrak.presentation.ui.format.toDurationLabel

private val SHEET_HORIZONTAL_PADDING = 24.dp

/**
 * The playing book's bookmarks: a button that bookmarks where playback is now, then the bookmarks
 * in order through the book. Tapping one goes there, keeping play or pause as it was.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun BookmarksSheet(
    bookmarks: List<Bookmark>,
    positionSeconds: Double,
    onAdd: () -> Unit,
    onOpen: (Bookmark) -> Unit,
    onRename: (Bookmark) -> Unit,
    onDelete: (Bookmark) -> Unit,
    onDismiss: () -> Unit,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    PlayerBottomSheet(
        onDismiss = onDismiss,
        title = stringResource(R.string.now_playing_bookmarks),
        contentPadding = PaddingValues(top = 16.dp, bottom = 24.dp),
        titlePadding = PaddingValues(horizontal = SHEET_HORIZONTAL_PADDING),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.Start,
    ) {
        Button(
            onClick = onAdd,
            shapes = ButtonDefaults.shapes(),
            contentPadding =
                ButtonDefaults.contentPaddingFor(
                    ButtonDefaults.MediumContainerHeight,
                    hasStartIcon = true,
                ),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = ButtonDefaults.MediumContainerHeight)
                    .padding(horizontal = SHEET_HORIZONTAL_PADDING),
        ) {
            Icon(
                imageVector = Icons.Rounded.BookmarkAdd,
                contentDescription = null,
                modifier = Modifier.size(ButtonDefaults.iconSizeFor(ButtonDefaults.MediumContainerHeight)),
            )
            Spacer(modifier = Modifier.width(ButtonDefaults.iconSpacingFor(ButtonDefaults.MediumContainerHeight)))
            Text(
                text =
                    stringResource(
                        R.string.bookmarks_add,
                        positionSeconds.toLong().coerceAtLeast(0L).toDurationLabel(),
                    ),
                style = ButtonDefaults.textStyleFor(ButtonDefaults.MediumContainerHeight),
            )
        }
        // the sheet shows its own snackbars ("Bookmark deleted · Undo"): the app's sit behind it
        Box(modifier = Modifier.fillMaxWidth()) {
            BookmarksList(bookmarks, onOpen, onRename, onDelete)
            SnackbarHost(hostState = snackbarHostState, modifier = Modifier.align(Alignment.BottomCenter)) {
                AbstrakSnackbar(it)
            }
        }
    }
}

@Composable
private fun BookmarksList(
    bookmarks: List<Bookmark>,
    onOpen: (Bookmark) -> Unit,
    onRename: (Bookmark) -> Unit,
    onDelete: (Bookmark) -> Unit,
) {
    if (bookmarks.isEmpty()) {
        BookmarksEmptyState()
    } else {
        LazyColumn(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp),
        ) {
            items(
                items = bookmarks,
                key = { it.timeSeconds },
                contentType = { "bookmark" },
            ) { bookmark ->
                BookmarkRow(
                    bookmark = bookmark,
                    onClick = { onOpen(bookmark) },
                    onRename = { onRename(bookmark) },
                    onDelete = { onDelete(bookmark) },
                )
            }
        }
    }
}

@Composable
private fun BookmarksEmptyState() {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = SHEET_HORIZONTAL_PADDING, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.BookmarkBorder,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(40.dp),
        )
        Text(
            text = stringResource(R.string.bookmarks_empty_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Text(
            text = stringResource(R.string.bookmarks_empty_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
