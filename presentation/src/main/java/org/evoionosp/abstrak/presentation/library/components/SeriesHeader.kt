package org.evoionosp.abstrak.presentation.library.components
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import org.evoionosp.abstrak.presentation.R

/** The name over a series' books, or over the ones outside any while [series] is null. */
@Composable
internal fun SeriesHeader(
    series: String?,
    bookCount: Int,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth().semantics(mergeDescendants = true) { heading() }) {
        Text(
            text = series ?: stringResource(R.string.library_no_series),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = pluralStringResource(R.plurals.library_books_count, bookCount, bookCount),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
