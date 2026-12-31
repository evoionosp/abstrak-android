package org.evoionosp.abstrak.presentation.ui.catalog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.card.TonalCard
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakShapes
import org.evoionosp.abstrak.presentation.ui.model.LibraryUiModel
import org.evoionosp.abstrak.presentation.ui.names.shownLibraryName

/**
 * A library that has never synced and can't sync now: says why, and, with [offerOtherLibraries], leads to another
 * library. In place of an endless spinner or a "nothing here" that isn't true.
 */
@Composable
internal fun LibraryNotSynced(
    libraryName: String?,
    reason: CatalogError,
    isOfflineMode: Boolean,
    libraries: List<LibraryUiModel>,
    selectedLibraryId: String?,
    onLibrarySelected: (String) -> Unit,
    modifier: Modifier = Modifier,
    offerOtherLibraries: Boolean = true,
) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    TonalCard(
        modifier = modifier.fillMaxWidth(),
        shape = AbstrakShapes.card,
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text =
                if (selectedLibraryId != null) {
                    stringResource(R.string.catalog_not_synced_title, shownLibraryName(libraryName))
                } else {
                    stringResource(R.string.startup_catalog_error_title)
                },
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text =
                stringResource(
                    when {
                        reason != CatalogError.CONNECTIVITY_UNAVAILABLE -> R.string.catalog_not_synced_failed
                        isOfflineMode -> R.string.catalog_not_synced_offline_mode
                        else -> R.string.catalog_not_synced_offline
                    },
                ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (offerOtherLibraries && libraries.size > 1) {
            TextButton(onClick = { choosing = true }) {
                Text(text = stringResource(R.string.catalog_choose_library))
            }
        }
    }
    if (choosing) {
        LibraryPickerSheet(
            libraries = libraries,
            selectedLibraryId = selectedLibraryId,
            onLibrarySelected = { libraryId ->
                choosing = false
                if (libraryId != selectedLibraryId) onLibrarySelected(libraryId)
            },
            onDismiss = { choosing = false },
        )
    }
}
