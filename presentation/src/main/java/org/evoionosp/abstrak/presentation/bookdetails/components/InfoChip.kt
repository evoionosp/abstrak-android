package org.evoionosp.abstrak.presentation.bookdetails.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * A chip that only tells: an assist chip's look without its button, for the book's facts and the
 * names in its credits. [icon], when there is one, leads the label; [labelDescription] is what
 * TalkBack says for [label].
 */
@Composable
internal fun InfoChip(
    label: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    labelDescription: String? = null,
) {
    Surface(
        modifier = modifier,
        shape = AssistChipDefaults.shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            // a minimum, so a large font grows the chip instead of clipping its label
            modifier =
                Modifier
                    .heightIn(min = AssistChipDefaults.Height)
                    .padding(start = if (icon != null) 8.dp else 16.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(AssistChipDefaults.IconSize),
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                modifier =
                    if (labelDescription != null) {
                        Modifier.semantics { contentDescription = labelDescription }
                    } else {
                        Modifier
                    },
            )
        }
    }
}
