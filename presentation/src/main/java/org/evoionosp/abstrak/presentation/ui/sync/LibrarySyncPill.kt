package org.evoionosp.abstrak.presentation.ui.sync
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.presentation.R

/**
 * The library's sync status as a small pill: its icon and words on its tone's container color.
 * Tapping it opens the sync sheet.
 */
@Composable
fun LibrarySyncPill(
    model: LibrarySyncStatusModel,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val (containerColor, contentColor) = model.tone.containerColors()
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Row(
            modifier =
                Modifier
                    .heightIn(min = LibrarySyncPillDefaults.Height)
                    .padding(horizontal = LibrarySyncPillDefaults.HorizontalPadding),
            horizontalArrangement = Arrangement.spacedBy(LibrarySyncPillDefaults.IconSpacing),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = model.tone.icon,
                contentDescription = null,
                modifier = Modifier.size(LibrarySyncPillDefaults.IconSize),
            )
            Text(
                text = model.text(),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The library's sync status as just its icon, in its tone's color, with nothing behind it. */
@Composable
fun LibrarySyncIconButton(
    model: LibrarySyncStatusModel,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    IconButton(onClick = onClick, modifier = modifier) {
        Icon(
            imageVector = model.tone.icon,
            contentDescription = stringResource(R.string.library_sync_status_desc, model.text()),
            tint = model.tone.iconColor(),
        )
    }
}

object LibrarySyncPillDefaults {
    val Height = 28.dp
    val HorizontalPadding = 10.dp
    val IconSize = 16.dp
    val IconSpacing = 6.dp
}
