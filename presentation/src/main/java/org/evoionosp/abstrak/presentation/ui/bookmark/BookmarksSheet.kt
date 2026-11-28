package org.evoionosp.abstrak.presentation.ui.bookmark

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
import org.evoionosp.abstrak.presentation.designsystem.component.sheet.SurfaceBottomSheet
import org.evoionosp.abstrak.presentation.designsystem.component.snackbar.AbstrakSnackbar
import org.evoionosp.abstrak.presentation.ui.format.toDurationLabel

private val SheetHorizontalPadding = 24.dp

/**
 * The book's bookmarks, the same sheet in Now Playing and on Book Details, in order through the
 * book; tapping one opens it, and its menu renames or deletes it. [addButton] goes on top where
 * bookmarks can be added (Now Playing's [AddBookmarkButton]). The sheet shows its own snackbars
 * ("Bookmark deleted · Undo"), since the app's sit behind it.
 *
 * @param onOpen what tapping a bookmark does: Now Playing goes there, Book Details plays from it.
 */
@Composable
fun BookmarksSheet(
    bookmarks: List<Bookmark>,
    onOpen: (Bookmark) -> Unit,
    onRename: (Bookmark) -> Unit,
    onDelete: (Bookmark) -> Unit,
    onDismiss: () -> Unit,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    addButton: (@Composable () -> Unit)? = null,
) {
    SurfaceBottomSheet(
        onDismiss = onDismiss,
        title = stringResource(R.string.now_playing_bookmarks),
        contentPadding = PaddingValues(top = 16.dp, bottom = 24.dp),
        titlePadding = PaddingValues(horizontal = SheetHorizontalPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.Start,
    ) {
        addButton?.let { button ->
            Box(modifier = Modifier.padding(horizontal = SheetHorizontalPadding)) { button() }
        }
        Box(modifier = Modifier.fillMaxWidth()) {
            if (bookmarks.isEmpty()) {
                BookmarksEmptyState(canAddHere = addButton != null)
            } else {
                BookmarksList(bookmarks, onOpen, onRename, onDelete)
            }
            SnackbarHost(hostState = snackbarHostState, modifier = Modifier.align(Alignment.BottomCenter)) {
                AbstrakSnackbar(it)
            }
        }
    }
}

/** "Add bookmark · 12:34": bookmarks the second playback is at. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AddBookmarkButton(
    positionSeconds: Double,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val height = ButtonDefaults.MediumContainerHeight
    Button(
        onClick = onClick,
        shapes = ButtonDefaults.shapes(),
        contentPadding = ButtonDefaults.contentPaddingFor(height, hasStartIcon = true),
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = height),
    ) {
        Icon(
            imageVector = Icons.Rounded.BookmarkAdd,
            contentDescription = null,
            modifier = Modifier.size(ButtonDefaults.iconSizeFor(height)),
        )
        Spacer(modifier = Modifier.width(ButtonDefaults.iconSpacingFor(height)))
        Text(
            text = stringResource(R.string.bookmarks_add, positionSeconds.toLong().coerceAtLeast(0L).toDurationLabel()),
            style = ButtonDefaults.textStyleFor(height),
        )
    }
}

@Composable
private fun BookmarksList(
    bookmarks: List<Bookmark>,
    onOpen: (Bookmark) -> Unit,
    onRename: (Bookmark) -> Unit,
    onDelete: (Bookmark) -> Unit,
) {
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

/** No bookmarks: how they're made, from here or, where they can't be, from Now Playing. */
@Composable
private fun BookmarksEmptyState(canAddHere: Boolean) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = SheetHorizontalPadding, vertical = 24.dp),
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
            text =
                stringResource(
                    if (canAddHere) R.string.bookmarks_empty_body else R.string.bookmarks_empty_body_elsewhere,
                ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
