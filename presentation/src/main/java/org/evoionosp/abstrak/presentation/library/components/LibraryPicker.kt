package org.evoionosp.abstrak.presentation.library.components
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import org.evoionosp.abstrak.presentation.ui.catalog.LibraryPickerSheet
import org.evoionosp.abstrak.presentation.ui.model.LibraryUiModel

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
