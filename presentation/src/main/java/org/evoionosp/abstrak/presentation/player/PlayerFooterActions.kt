package org.evoionosp.abstrak.presentation.player
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.text.ProvideDefaultFontScale
import org.evoionosp.abstrak.presentation.designsystem.component.text.rememberSharedLabelSize
import org.evoionosp.abstrak.presentation.designsystem.component.text.sizeAtDefaultScale
import org.evoionosp.abstrak.presentation.player.sheets.PlayerSheet

private val FooterActionPadding = 4.dp
private val FooterIconSize = 24.dp
private val FooterLabelSpacing = 4.dp
private const val FOOTER_ACTIONS = 4

/**
 * Four actions, each in a quarter of the row: an icon, or a value standing in for one (sleep, speed) that keeps its
 * size at every text size as the icons do, over a label. The labels sit on one line in one size, shrinking together at
 * large text; when one still doesn't fit its quarter, the actions share the row by their widths instead.
 */
@Composable
internal fun PlayerFooterActions(
    sleepLabel: String,
    speedLabel: String,
    hasBookmarks: Boolean,
    onOpenSheet: (PlayerSheet) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val roomPx =
            with(LocalDensity.current) {
                constraints.maxWidth.toFloat() / FOOTER_ACTIONS -
                    (FooterActionPadding * 2).toPx()
            }
        val sleep = stringResource(R.string.now_playing_sleep)
        val speed = stringResource(R.string.now_playing_speed)
        val chapters = stringResource(R.string.now_playing_chapters)
        val bookmarks = stringResource(R.string.now_playing_bookmarks)
        val style = MaterialTheme.typography.labelSmall
        val labels = listOf(sleep, speed, chapters, bookmarks)
        val labelSize = rememberSharedLabelSize(labels, roomPx, style, style.sizeAtDefaultScale())
        val labelStyle = style.copy(fontSize = labelSize)
        Layout(
            modifier = Modifier.fillMaxWidth(),
            content = {
                FooterValueAction(
                    value = sleepLabel,
                    label = sleep,
                    labelStyle = labelStyle,
                    onClick = { onOpenSheet(PlayerSheet.SLEEP) },
                )
                FooterValueAction(
                    value = speedLabel,
                    label = speed,
                    labelStyle = labelStyle,
                    onClick = { onOpenSheet(PlayerSheet.SPEED) },
                )
                FooterIconAction(
                    icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                    label = chapters,
                    labelStyle = labelStyle,
                    onClick = { onOpenSheet(PlayerSheet.CHAPTERS) },
                )
                FooterIconAction(
                    icon = if (hasBookmarks) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                    label = bookmarks,
                    labelStyle = labelStyle,
                    onClick = { onOpenSheet(PlayerSheet.BOOKMARKS) },
                )
            },
        ) { measurables, constraints ->
            val rowWidth = constraints.maxWidth
            val slotWidth = rowWidth / measurables.size
            val widths = measurables.map { it.maxIntrinsicWidth(constraints.maxHeight) }
            val sharesByWidth = widths.max() > slotWidth && widths.sum() <= rowWidth
            val itemWidths = if (sharesByWidth) widths else List(widths.size) { widths.max().coerceAtMost(slotWidth) }
            val placeables =
                measurables.mapIndexed { index, measurable ->
                    measurable.measure(
                        constraints.copy(minWidth = itemWidths[index], maxWidth = itemWidths[index], minHeight = 0),
                    )
                }
            val gap = (rowWidth - itemWidths.sum()) / (placeables.size + 1)
            val height = placeables.maxOf { it.height }.coerceAtLeast(constraints.minHeight)
            layout(rowWidth, height) {
                placeables.forEachIndexed { index, placeable ->
                    val x =
                        if (sharesByWidth) {
                            gap * (index + 1) + itemWidths.take(index).sum()
                        } else {
                            rowWidth * (2 * index + 1) / (2 * placeables.size) - itemWidths[index] / 2
                        }
                    placeable.placeRelative(x = x, y = 0)
                }
            }
        }
    }
}

@Composable
private fun FooterValueAction(
    value: String,
    label: String,
    labelStyle: TextStyle,
    onClick: () -> Unit,
) {
    FooterAction(label = label, labelStyle = labelStyle, onClick = onClick) {
        ProvideDefaultFontScale {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun FooterIconAction(
    icon: ImageVector,
    label: String,
    labelStyle: TextStyle,
    onClick: () -> Unit,
) {
    FooterAction(label = label, labelStyle = labelStyle, onClick = onClick) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(FooterIconSize),
        )
    }
}

@Composable
private fun FooterAction(
    label: String,
    labelStyle: TextStyle,
    onClick: () -> Unit,
    top: @Composable () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .clip(MaterialTheme.shapes.medium)
                .clickable(role = Role.Button, onClick = onClick)
                .padding(FooterActionPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(FooterLabelSpacing),
    ) {
        // an icon and a value take the same height, so every label sits on the same line
        Box(modifier = Modifier.height(FooterIconSize), contentAlignment = Alignment.Center) {
            top()
        }
        Text(
            text = label,
            style = labelStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
