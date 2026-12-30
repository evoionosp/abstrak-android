package org.evoionosp.abstrak.presentation.library.components
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.SortByAlpha
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.domain.catalog.model.LibrarySort
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.sheet.AbstrakBottomSheet
import org.evoionosp.abstrak.presentation.ui.catalog.LibraryViewAction

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun LibraryOptionsSheet(
    showAsList: Boolean,
    hideFinished: Boolean,
    groupBySeries: Boolean,
    sort: LibrarySort,
    onAction: (LibraryViewAction) -> Unit,
    onDismiss: () -> Unit,
) {
    AbstrakBottomSheet(
        onDismiss = onDismiss,
        title = null,
        skipPartiallyExpanded = true,
        contentPadding = LibraryOptionsSheetDefaults.ContentPadding,
        verticalArrangement = Arrangement.spacedBy(LibraryOptionsSheetDefaults.GroupSpacing),
        scrollable = true,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            SwitchOption(
                index = 0,
                label = stringResource(R.string.library_show_as_list),
                icon = Icons.AutoMirrored.Rounded.FormatListBulleted,
                checked = showAsList,
                onCheckedChange = { onAction(LibraryViewAction.ShowAsList(it)) },
            )
            SwitchOption(
                index = 1,
                label = stringResource(R.string.library_hide_finished),
                icon = Icons.Rounded.VisibilityOff,
                checked = hideFinished,
                onCheckedChange = { onAction(LibraryViewAction.HideFinished(it)) },
            )
            SwitchOption(
                index = 2,
                label = stringResource(R.string.library_group_by_series),
                icon = Icons.Rounded.CollectionsBookmark,
                checked = groupBySeries,
                onCheckedChange = { onAction(LibraryViewAction.GroupBySeries(it)) },
            )
        }
        SortOptions(
            sort = sort,
            enabled = !groupBySeries,
            onSortBy = { onAction(LibraryViewAction.SortBy(it)) },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SwitchOption(
    index: Int,
    label: String,
    icon: ImageVector,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    SegmentedListItem(
        checked = checked,
        onCheckedChange = onCheckedChange,
        shapes = ListItemDefaults.segmentedShapes(index = index, count = LibraryOptionsSheetDefaults.SWITCHES),
        leadingContent = { Icon(imageVector = icon, contentDescription = null) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        content = { Text(label) },
    )
}

/** What the books are sorted by, which unfolds to the choices: the one chosen shows its direction, and turns it. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SortOptions(
    sort: LibrarySort,
    enabled: Boolean,
    onSortBy: (LibrarySort.By) -> Unit,
) {
    var unfolded by rememberSaveable { mutableStateOf(false) }
    val expanded = unfolded && enabled
    val chevronRotation by animateFloatAsState(targetValue = if (expanded) 180f else 0f, label = "sortChevron")
    val choices = LibrarySort.By.entries
    val count = if (expanded) choices.size + 1 else 1

    fun fold(open: Boolean): Boolean {
        unfolded = open
        return true
    }
    Column {
        SegmentedListItem(
            onClick = { fold(!expanded) },
            shapes = ListItemDefaults.segmentedShapes(index = 0, count = count),
            modifier =
                Modifier.semantics {
                    if (enabled) {
                        if (expanded) {
                            collapse { fold(false) }
                        } else {
                            expand { fold(true) }
                        }
                    }
                },
            enabled = enabled,
            leadingContent = { Icon(imageVector = Icons.AutoMirrored.Rounded.Sort, contentDescription = null) },
            trailingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(text = stringResource(sort.by.label), style = MaterialTheme.typography.bodyMedium)
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = null,
                        modifier = Modifier.padding(start = 4.dp).rotate(chevronRotation),
                    )
                }
            },
            supportingContent =
                if (enabled) {
                    null
                } else {
                    { Text(stringResource(R.string.library_sort_off_grouped)) }
                },
            content = { Text(stringResource(R.string.library_sort_by)) },
        )
        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier.padding(top = ListItemDefaults.SegmentedGap),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                choices.forEachIndexed { index, by ->
                    val selected = by == sort.by
                    SegmentedListItem(
                        selected = selected,
                        onClick = { onSortBy(by) },
                        shapes = ListItemDefaults.segmentedShapes(index = index + 1, count = choices.size + 1),
                        leadingContent = { Icon(imageVector = by.icon, contentDescription = null) },
                        trailingContent = if (selected) ({ SortDirection(sort.isDescending) }) else null,
                        content = { Text(stringResource(by.label)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SortDirection(isDescending: Boolean) {
    Icon(
        imageVector = if (isDescending) Icons.Rounded.ArrowDownward else Icons.Rounded.ArrowUpward,
        contentDescription =
            stringResource(if (isDescending) R.string.library_sort_descending else R.string.library_sort_ascending),
    )
}

private val LibrarySort.By.label: Int
    get() =
        when (this) {
            LibrarySort.By.TITLE -> R.string.library_sort_title
            LibrarySort.By.AUTHOR -> R.string.library_sort_author
            LibrarySort.By.ADDED -> R.string.library_sort_added
            LibrarySort.By.UPDATED -> R.string.library_sort_updated
        }

private val LibrarySort.By.icon: ImageVector
    get() =
        when (this) {
            LibrarySort.By.TITLE -> Icons.Rounded.SortByAlpha
            LibrarySort.By.AUTHOR -> Icons.Rounded.Person
            LibrarySort.By.ADDED -> Icons.Rounded.CalendarToday
            LibrarySort.By.UPDATED -> Icons.Rounded.Update
        }

private object LibraryOptionsSheetDefaults {
    const val SWITCHES = 3
    val GroupSpacing = 12.dp
    val ContentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp)
}
