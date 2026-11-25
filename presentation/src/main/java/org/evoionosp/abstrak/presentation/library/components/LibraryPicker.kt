package org.evoionosp.abstrak.presentation.library.components
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.header.HeaderPill
import org.evoionosp.abstrak.presentation.designsystem.component.header.HeaderPillDefaults
import org.evoionosp.abstrak.presentation.designsystem.component.header.HeaderPillTitle
import org.evoionosp.abstrak.presentation.designsystem.component.sheet.AbstrakBottomSheet
import org.evoionosp.abstrak.presentation.ui.model.LibraryUiModel

/** The selected library's name as a pill; tapping it opens a sheet of every library to switch to. */
@Composable
internal fun LibraryPicker(
    libraries: List<LibraryUiModel>,
    selectedLibraryId: String?,
    selectedLibraryName: String?,
    onLibrarySelected: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (libraries.isEmpty()) return
    var showSheet by rememberSaveable { mutableStateOf(false) }
    HeaderPill(modifier = modifier) {
        TextButton(
            onClick = { showSheet = true },
            contentPadding = HeaderPillDefaults.ContentPadding,
        ) {
            HeaderPillTitle(
                text = selectedLibraryName.orEmpty(),
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.size(8.dp))
            Icon(
                imageVector = Icons.Rounded.ArrowDropDown,
                contentDescription = stringResource(R.string.library_dropdown_label),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (showSheet) {
        LibraryPickerSheet(
            libraries = libraries,
            selectedLibraryId = selectedLibraryId,
            onLibrarySelected = { libraryId ->
                showSheet = false
                if (libraryId != selectedLibraryId) onLibrarySelected(libraryId)
            },
            onDismiss = { showSheet = false },
        )
    }
}

/** Every library as a Material 3 Expressive segmented list, the selected one highlighted and checked. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun LibraryPickerSheet(
    libraries: List<LibraryUiModel>,
    selectedLibraryId: String?,
    onLibrarySelected: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AbstrakBottomSheet(
        onDismiss = onDismiss,
        title = null,
        contentPadding = LibraryPickerSheetDefaults.ContentPadding,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            libraries.forEachIndexed { index, library ->
                val selected = library.id == selectedLibraryId
                SegmentedListItem(
                    selected = selected,
                    onClick = { onLibrarySelected(library.id) },
                    shapes = ListItemDefaults.segmentedShapes(index = index, count = libraries.size),
                    leadingContent = {
                        Icon(imageVector = Icons.AutoMirrored.Rounded.LibraryBooks, contentDescription = null)
                    },
                    trailingContent =
                        if (selected) {
                            { Icon(imageVector = Icons.Rounded.Check, contentDescription = null) }
                        } else {
                            null
                        },
                    content = { Text(library.name) },
                )
            }
        }
    }
}

internal object LibraryPickerSheetDefaults {
    val ContentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp)
}
