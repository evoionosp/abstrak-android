package org.evoionosp.abstrak.presentation.ui.catalog
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.state.EmptyState

/** What a finished sync found nothing in: the server's libraries, or, [hasLibrary], the library's books. */
@Composable
internal fun CatalogEmptyState(
    hasLibrary: Boolean,
    modifier: Modifier = Modifier,
) {
    EmptyState(
        title = stringResource(if (hasLibrary) R.string.home_no_books else R.string.home_no_libraries),
        subtitle = stringResource(if (hasLibrary) R.string.home_no_books_hint else R.string.home_no_libraries_hint),
        modifier = modifier,
    )
}
