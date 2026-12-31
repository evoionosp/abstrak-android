package org.evoionosp.abstrak.presentation.ui.catalog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.presentation.designsystem.component.sheet.AbstrakBottomSheet
import org.evoionosp.abstrak.presentation.ui.model.LibraryUiModel
import org.evoionosp.abstrak.presentation.ui.names.shownLibraryName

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
                    content = { Text(shownLibraryName(library.name)) },
                )
            }
        }
    }
}

internal object LibraryPickerSheetDefaults {
    val ContentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp)
}
