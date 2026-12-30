package org.evoionosp.abstrak.presentation.bookdetails.components
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.bookdetails.BookDetailsUiState
import org.evoionosp.abstrak.presentation.bookdetails.DetailsState
import org.evoionosp.abstrak.presentation.bookdetails.Offline
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogPlaceholderDefaults
import org.evoionosp.abstrak.presentation.ui.catalog.LinePlaceholder

/**
 * In the description's place: placeholders while the book's details load, or a retry once they couldn't. Offline,
 * there's no retry: they load by themselves once the server is in reach again.
 */
internal fun LazyListScope.missingDetails(
    state: BookDetailsUiState,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (state.info.description != null) return
    when (state.details) {
        DetailsState.LOADING -> {
            item(key = "about_placeholder", contentType = "about_placeholder") {
                BookAboutPlaceholder(modifier = modifier)
            }
        }

        DetailsState.UNAVAILABLE -> {
            item(key = "details_unavailable", contentType = "details_unavailable") {
                BookDetailsUnavailable(offline = state.offline, onRetry = onRetry, modifier = modifier)
            }
        }

        DetailsState.LOADED -> {
            Unit
        }
    }
}

/**
 * Where the chips the book's details bring will go, while they load. The first stands for the chapters' chip, within
 * the touch target it will have, so the row is as tall as it will be.
 */
@Composable
internal fun DetailChipPlaceholders() {
    val color = CatalogPlaceholderDefaults.color()
    BookDetailsPlaceholderDefaults.ChipWidths.forEachIndexed { index, width ->
        Box(
            modifier = if (index == 0) Modifier.minimumInteractiveComponentSize() else Modifier,
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier =
                    Modifier
                        .size(width = width, height = BookDetailsPlaceholderDefaults.ChipHeight)
                        .clip(BookDetailsPlaceholderDefaults.ChipShape)
                        .background(color),
            )
        }
    }
}

/** The About section's shape while the book's details load, read by TalkBack as their loading. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BookAboutPlaceholder(modifier: Modifier = Modifier) {
    val loading = stringResource(R.string.book_details_details_loading)
    val color = CatalogPlaceholderDefaults.color()
    Column(modifier = modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = loading }) {
        Text(
            text = stringResource(R.string.book_details_about),
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(8.dp))
        BookDetailsPlaceholderDefaults.AboutLineWidths.forEach { width ->
            LinePlaceholder(style = MaterialTheme.typography.bodyMedium, widthFraction = width, color = color)
        }
    }
}

/** The book's details couldn't load, and nothing on the device has them: says so, with a retry while online. */
@Composable
private fun BookDetailsUnavailable(
    offline: Offline?,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text =
                stringResource(
                    when (offline) {
                        null -> R.string.book_details_details_unavailable
                        Offline.NO_CONNECTION -> R.string.book_details_details_offline
                        Offline.OFFLINE_MODE -> R.string.book_details_details_offline_mode
                    },
                ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (offline == null) {
            TextButton(onClick = onRetry, contentPadding = PaddingValues(horizontal = 0.dp)) {
                Text(text = stringResource(R.string.retry))
            }
        }
    }
}

internal object BookDetailsPlaceholderDefaults {
    /** An assist chip's height. */
    val ChipHeight = 32.dp
    val ChipShape = RoundedCornerShape(8.dp)
    val ChipWidths = listOf(104.dp, 72.dp, 88.dp)
    val AboutLineWidths = listOf(1f, 1f, 1f, 0.6f)
}
