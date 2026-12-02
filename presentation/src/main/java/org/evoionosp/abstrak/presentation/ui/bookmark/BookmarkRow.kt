package org.evoionosp.abstrak.presentation.ui.bookmark

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.domain.bookmark.model.Bookmark
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.theme.hyphenated
import org.evoionosp.abstrak.presentation.ui.format.toDurationLabel

/** [canPlay] false leaves the row's tap, which plays from the bookmark, off; its menu still works. */
@Composable
fun BookmarkRow(
    bookmark: Bookmark,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = BookmarkRowDefaults.ContentPadding,
    canPlay: Boolean = true,
) {
    val alpha = if (canPlay) 1f else BookmarkRowDefaults.DISABLED_ALPHA
    var menuOpen by remember { mutableStateOf(false) }
    val renameLabel = stringResource(R.string.bookmark_rename)
    val deleteLabel = stringResource(R.string.bookmark_delete)
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clickable(enabled = canPlay, role = Role.Button, onClick = onClick)
                .semantics {
                    customActions =
                        listOf(
                            CustomAccessibilityAction(renameLabel) {
                                onRename()
                                true
                            },
                            CustomAccessibilityAction(deleteLabel) {
                                onDelete()
                                true
                            },
                        )
                }.padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Bookmark,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary.copy(alpha = alpha),
            modifier = Modifier.size(24.dp),
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = bookmark.title,
                style = MaterialTheme.typography.bodyLarge.hyphenated(),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = bookmark.timeSeconds.toLong().toDurationLabel(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha),
            )
        }
        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = stringResource(R.string.bookmark_options_desc, bookmark.title),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            DropdownMenuPopup(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuGroup(shapes = MenuDefaults.groupShape(index = 0, count = 1)) {
                    DropdownMenuItem(
                        onClick = {
                            menuOpen = false
                            onRename()
                        },
                        text = { Text(text = renameLabel) },
                        shape = MenuDefaults.itemShape(index = 0, count = 2).shape,
                        leadingIcon = { Icon(imageVector = Icons.Rounded.Edit, contentDescription = null) },
                    )
                    DropdownMenuItem(
                        onClick = {
                            menuOpen = false
                            onDelete()
                        },
                        text = { Text(text = deleteLabel) },
                        shape = MenuDefaults.itemShape(index = 1, count = 2).shape,
                        leadingIcon = { Icon(imageVector = Icons.Rounded.Delete, contentDescription = null) },
                    )
                }
            }
        }
    }
}

object BookmarkRowDefaults {
    val ContentPadding = PaddingValues(start = 24.dp, end = 12.dp, top = 8.dp, bottom = 8.dp)
    const val DISABLED_ALPHA = 0.38f
}
