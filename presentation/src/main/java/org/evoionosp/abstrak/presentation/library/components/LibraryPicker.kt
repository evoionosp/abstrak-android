package org.evoionosp.abstrak.presentation.library.components
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonElevation
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.header.HeaderPillDefaults
import org.evoionosp.abstrak.presentation.designsystem.component.header.HeaderPillTitle
import org.evoionosp.abstrak.presentation.ui.catalog.LibraryPickerSheet
import org.evoionosp.abstrak.presentation.ui.model.LibraryUiModel
import org.evoionosp.abstrak.presentation.ui.names.shownLibraryName

/**
 * The library shown, which opens the others to switch to, joined to the button for how its books show, which is off
 * without [hasBooks].
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun LibraryPicker(
    libraries: List<LibraryUiModel>,
    selectedLibraryId: String?,
    selectedLibraryName: String?,
    hasBooks: Boolean,
    onLibrarySelected: (String) -> Unit,
    onOpenOptions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (libraries.isEmpty()) return
    var showSheet by rememberSaveable { mutableStateOf(false) }
    val height = HeaderPillDefaults.Height
    Row(
        // the button grows with the library's name at large text
        modifier = modifier.heightIn(min = height).height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(SplitButtonDefaults.Spacing),
    ) {
        SplitButtonDefaults.LeadingButton(
            onClick = { showSheet = true },
            modifier = Modifier.weight(1f).fillMaxHeight(),
            shapes = SplitButtonDefaults.leadingButtonShapesFor(height),
            colors = LibraryPickerDefaults.colors(),
            elevation = LibraryPickerDefaults.elevation(),
            contentPadding = LibraryPickerDefaults.ContentPadding,
        ) {
            val name = if (selectedLibraryId == null) "" else shownLibraryName(selectedLibraryName)
            HeaderPillTitle(text = name, modifier = Modifier.weight(1f))
            Icon(
                imageVector = Icons.Rounded.ArrowDropDown,
                contentDescription = stringResource(R.string.library_dropdown_label),
                modifier = Modifier.padding(start = 8.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        SplitButtonDefaults.TrailingButton(
            onClick = onOpenOptions,
            modifier = Modifier.fillMaxHeight(),
            enabled = hasBooks,
            shapes = SplitButtonDefaults.trailingButtonShapesFor(height),
            colors = LibraryPickerDefaults.colors(),
            elevation = LibraryPickerDefaults.elevation(),
            contentPadding = SplitButtonDefaults.trailingButtonContentPaddingFor(height),
        ) {
            Icon(
                imageVector = Icons.Rounded.Tune,
                contentDescription = stringResource(R.string.library_options),
                modifier = Modifier.size(LibraryPickerDefaults.OptionsIconSize),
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

private object LibraryPickerDefaults {
    val ContentPadding = PaddingValues(start = 20.dp, top = 8.dp, end = 12.dp, bottom = 8.dp)

    /** The profile button's, at the other end of the header. */
    val OptionsIconSize = 28.dp

    @Composable
    fun colors(): ButtonColors =
        ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            // off, only the icon fades: the two halves stay one control
            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        )

    /** A header pill's, pressed, off or not. */
    @Composable
    fun elevation(): ButtonElevation =
        HeaderPillDefaults.ShadowElevation.let {
            ButtonDefaults.buttonElevation(
                defaultElevation = it,
                pressedElevation = it,
                focusedElevation = it,
                hoveredElevation = it,
                disabledElevation = it,
            )
        }
}
