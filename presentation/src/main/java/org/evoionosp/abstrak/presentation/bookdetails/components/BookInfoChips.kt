package org.evoionosp.abstrak.presentation.bookdetails.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.bookdetails.BookDetailsUiState
import org.evoionosp.abstrak.presentation.ui.format.formatStorageSize

/**
 * Facts about the book as a row of chips: length, chapters and bookmarks (which open their sheets),
 * size, year, series, genres and language. Only the chapters and bookmarks chips do anything.
 */
@Composable
internal fun BookInfoChips(
    state: BookDetailsUiState,
    onChaptersClick: () -> Unit,
    onBookmarksClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp),
) {
    val info = state.info
    val lengthSeconds = state.totalSeconds.takeIf { it > 0 } ?: state.audiobook?.durationInSeconds?.toDouble()
    val length = lengthSeconds?.let { shortDuration(it) }
    val spokenLength = lengthSeconds?.let { spokenDuration(it) }
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(contentPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        // the chapters and bookmarks chips keep a 48dp touch target around their 32dp chip; the others line up with their middle
        verticalAlignment = Alignment.CenterVertically,
    ) {
        length?.let { InfoChip(icon = Icons.Rounded.Schedule, label = it, labelDescription = spokenLength) }
        if (state.chapters.isNotEmpty()) {
            SheetChip(
                icon = Icons.AutoMirrored.Rounded.FormatListBulleted,
                label =
                    pluralStringResource(
                        R.plurals.book_details_chapters_count,
                        state.chapters.size,
                        state.chapters.size,
                    ),
                onClick = onChaptersClick,
            )
        }
        // bookmarks are added in Now Playing, so the chip shows once there are some
        if (state.bookmarks.isNotEmpty()) {
            SheetChip(
                icon = Icons.Rounded.Bookmarks,
                label =
                    pluralStringResource(
                        R.plurals.book_details_bookmarks_chip,
                        state.bookmarks.size,
                        state.bookmarks.size,
                    ),
                onClick = onBookmarksClick,
            )
        }
        info.sizeBytes?.let { InfoChip(icon = Icons.Rounded.Storage, label = formatStorageSize(it)) }
        info.publishedYear?.let { InfoChip(icon = Icons.Rounded.CalendarToday, label = it) }
        info.seriesName?.let { series ->
            InfoChip(
                icon = Icons.Rounded.AutoStories,
                label =
                    info.seriesSequence?.let { stringResource(R.string.book_details_series_number, series, it) }
                        ?: series,
            )
        }
        info.genres.forEach { InfoChip(icon = Icons.Rounded.Sell, label = it) }
        info.language?.let { InfoChip(icon = Icons.Rounded.Language, label = it) }
    }
}

/** A chip that only tells: an assist chip's look without its button. [labelDescription] is what TalkBack says for [label]. */
@Composable
private fun InfoChip(
    icon: ImageVector,
    label: String,
    labelDescription: String? = null,
) {
    Surface(shape = AssistChipDefaults.shape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(
            // a minimum, so a large font grows the chip instead of clipping its label
            modifier = Modifier.heightIn(min = AssistChipDefaults.Height).padding(start = 8.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(AssistChipDefaults.IconSize),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                modifier =
                    if (labelDescription !=
                        null
                    ) {
                        Modifier.semantics { contentDescription = labelDescription }
                    } else {
                        Modifier
                    },
            )
        }
    }
}

/** A chip that opens a sheet: an assist chip, with a chevron that sets it apart from the facts. */
@Composable
private fun SheetChip(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    AssistChip(
        onClick = onClick,
        label = { Text(text = label, maxLines = 1) },
        leadingIcon = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(AssistChipDefaults.IconSize),
            )
        },
        trailingIcon = {
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                modifier = Modifier.size(AssistChipDefaults.IconSize),
            )
        },
        colors =
            AssistChipDefaults.assistChipColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                labelColor = MaterialTheme.colorScheme.onSurface,
                leadingIconContentColor = MaterialTheme.colorScheme.primary,
                trailingIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
        border = null,
    )
}
