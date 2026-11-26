package org.evoionosp.abstrak.presentation.bookdetails.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.presentation.R

/** The top bar's height under the status bar. */
internal val BookDetailsTopBarHeight = 64.dp

/**
 * The back button floating over the book's header, on a tinted chip so it shows on any cover;
 * once the header's title scrolls under it ([collapsed]), the bar fills in and takes the title.
 */
@Composable
internal fun BookDetailsTopBar(
    title: String,
    collapsed: Boolean,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val containerColor by animateColorAsState(
        targetValue = if (collapsed) MaterialTheme.colorScheme.surfaceContainer else Color.Transparent,
        label = "BookDetailsTopBarContainer",
    )
    val buttonColor by animateColorAsState(
        targetValue =
            if (collapsed) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f),
        label = "BookDetailsTopBarButton",
    )
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .background(containerColor)
                .statusBarsPadding()
                .height(BookDetailsTopBarHeight)
                .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilledTonalIconButton(
            onClick = onBackClick,
            colors =
                IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = buttonColor,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = stringResource(R.string.preferences_back),
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        AnimatedVisibility(
            visible = collapsed,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier.weight(1f),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
