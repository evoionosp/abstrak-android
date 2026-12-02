package org.evoionosp.abstrak.presentation.bookdetails.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.OfflinePin
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RemoveDone
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.SplitButtonLayout
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.bookdetails.BookDetailsAction
import org.evoionosp.abstrak.presentation.bookdetails.BookDetailsUiState
import org.evoionosp.abstrak.presentation.bookdetails.DetailsState
import org.evoionosp.abstrak.presentation.bookdetails.offlineNotice
import org.evoionosp.abstrak.presentation.ui.download.DownloadButtonStatus
import org.evoionosp.abstrak.presentation.ui.download.DownloadUiState
import org.evoionosp.abstrak.presentation.ui.format.toDurationLabel

private val PrimaryActionHeight = ButtonDefaults.MediumContainerHeight
private val SecondaryActionHeight = 48.dp

@Composable
internal fun BookPrimaryActions(
    state: BookDetailsUiState,
    onAction: (BookDetailsAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PlayAndDownload(state = state, onAction = onAction)
            offlineNotice(state)?.let { notice ->
                Text(
                    text = notice,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            }
            ProgressActions(state = state, onAction = onAction)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PlayAndDownload(
    state: BookDetailsUiState,
    onAction: (BookDetailsAction) -> Unit,
) {
    val height = PrimaryActionHeight
    val (icon, label) =
        when {
            // the book playing here pauses where it is, the page staying open
            state.isPlaying -> {
                Icons.Rounded.Pause to stringResource(R.string.now_playing_pause)
            }

            state.isFinished -> {
                Icons.Rounded.Replay to stringResource(R.string.book_details_listen_again)
            }

            state.hasProgress -> {
                Icons.Rounded.PlayArrow to
                    stringResource(
                        R.string.book_details_continue_from,
                        state.progressSeconds.toLong().toDurationLabel(),
                    )
            }

            else -> {
                Icons.Rounded.PlayArrow to stringResource(R.string.play)
            }
        }
    SplitButtonLayout(
        leadingButton = {
            SplitButtonDefaults.LeadingButton(
                onClick = { onAction(if (state.isPlaying) BookDetailsAction.Pause else BookDetailsAction.Play) },
                enabled = state.isPlaying || state.canPlay,
                modifier = Modifier.fillMaxWidth(),
                shapes = SplitButtonDefaults.leadingButtonShapesFor(height),
                contentPadding = SplitButtonDefaults.leadingButtonContentPaddingFor(height),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(ButtonDefaults.iconSizeFor(height)),
                )
                Spacer(modifier = Modifier.width(ButtonDefaults.iconSpacingFor(height)))
                Text(
                    text = label,
                    style = ButtonDefaults.textStyleFor(height),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        trailingButton = {
            // a download needs the book's tracks, which come with its details, and the server; offline, a download
            // under way can still be cancelled, and a downloaded book deleted
            BookDownloadButton(
                download = state.bookDownload,
                enabled =
                    state.details == DetailsState.LOADED &&
                        (state.canDownload || state.bookDownload.status != DownloadButtonStatus.NOT_DOWNLOADED),
                onAction = onAction,
            )
        },
        modifier = Modifier.fillMaxWidth().heightIn(min = height),
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BookDownloadButton(
    download: DownloadUiState,
    enabled: Boolean,
    onAction: (BookDetailsAction) -> Unit,
) {
    val height = PrimaryActionHeight
    val iconSize = ButtonDefaults.iconSizeFor(height)
    SplitButtonDefaults.TrailingButton(
        onClick = {
            onAction(
                when (download.status) {
                    DownloadButtonStatus.NOT_DOWNLOADED -> BookDetailsAction.DownloadBook
                    DownloadButtonStatus.DOWNLOADING -> BookDetailsAction.CancelBookDownload
                    DownloadButtonStatus.DOWNLOADED -> BookDetailsAction.DeleteBookDownload
                },
            )
        },
        enabled = enabled,
        shapes = SplitButtonDefaults.trailingButtonShapesFor(height),
        contentPadding = SplitButtonDefaults.trailingButtonContentPaddingFor(height),
    ) {
        when (download.status) {
            DownloadButtonStatus.NOT_DOWNLOADED -> {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = stringResource(R.string.book_details_download_book),
                    modifier = Modifier.size(iconSize),
                )
            }

            DownloadButtonStatus.DOWNLOADING -> {
                Box(modifier = Modifier.size(iconSize), contentAlignment = Alignment.Center) {
                    val color = LocalContentColor.current
                    val progress = download.progressFraction
                    if (progress != null) {
                        CircularProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.size(iconSize),
                            color = color,
                            trackColor = color.copy(alpha = 0.3f),
                            strokeWidth = 2.5.dp,
                        )
                    } else {
                        CircularProgressIndicator(
                            modifier = Modifier.size(iconSize),
                            color = color,
                            trackColor = color.copy(alpha = 0.3f),
                            strokeWidth = 2.5.dp,
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.cancel_download),
                        modifier = Modifier.size(12.dp),
                    )
                }
            }

            DownloadButtonStatus.DOWNLOADED -> {
                Icon(
                    imageVector = Icons.Rounded.OfflinePin,
                    contentDescription = stringResource(R.string.downloaded_delete_action),
                    modifier = Modifier.size(iconSize),
                )
            }
        }
    }
}

/** Shows labels only when both fit whole on one line; else icons alone with tooltips, never a cut label. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ProgressActions(
    state: BookDetailsUiState,
    onAction: (BookDetailsAction) -> Unit,
) {
    if (state.isFinished) {
        // alone, it has the card's width to itself, and may break onto a second line rather than be cut short
        ProgressActionButton(
            action =
                ProgressAction(
                    icon = Icons.Rounded.RemoveDone,
                    label = stringResource(R.string.book_details_mark_not_finished),
                    action = BookDetailsAction.ResetProgress,
                    enabled = !state.isChangingPlace,
                ),
            onAction = onAction,
            shape = ButtonDefaults.shape,
            modifier = Modifier.fillMaxWidth(),
            maxLines = 2,
        )
        return
    }
    val actions =
        listOf(
            ProgressAction(
                icon = Icons.Rounded.TaskAlt,
                label = stringResource(R.string.book_details_mark_finished),
                action = BookDetailsAction.MarkFinished,
                enabled = state.totalSeconds > 0 && !state.isChangingPlace,
            ),
            ProgressAction(
                icon = Icons.Rounded.RestartAlt,
                label = stringResource(R.string.book_details_reset_progress),
                action = BookDetailsAction.ResetProgress,
                enabled = state.hasProgress && !state.isChangingPlace,
            ),
        )
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val showLabels = rememberLabelsFitSideBySide(actions.map { it.label }, constraints.maxWidth)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        ) {
            actions.forEachIndexed { index, action ->
                ProgressActionButton(
                    action = action,
                    onAction = onAction,
                    shape =
                        if (index == 0) {
                            ButtonGroupDefaults.connectedLeadingButtonShape
                        } else {
                            ButtonGroupDefaults.connectedTrailingButtonShape
                        },
                    modifier = Modifier.weight(1f),
                    showLabel = showLabels,
                )
            }
        }
    }
}

private data class ProgressAction(
    val icon: ImageVector,
    val label: String,
    val action: BookDetailsAction,
    val enabled: Boolean = true,
)

/** Whether each of [labels], beside its icon, fits on one line in half of [rowWidthPx]. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun rememberLabelsFitSideBySide(
    labels: List<String>,
    rowWidthPx: Int,
): Boolean {
    val measurer = rememberTextMeasurer()
    val style = ProgressActionDefaults.labelStyle
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    return remember(labels, rowWidthPx, style, density, layoutDirection) {
        with(density) {
            val padding = ProgressActionDefaults.ContentPadding
            // as the button lays them out: each part rounded to whole pixels
            val around =
                padding.calculateStartPadding(layoutDirection).roundToPx() +
                    padding.calculateEndPadding(layoutDirection).roundToPx() +
                    ProgressActionDefaults.IconSize.roundToPx() +
                    ProgressActionDefaults.IconSpacing.roundToPx()
            val widest = labels.maxOf { measurer.measure(it, style, maxLines = 1, softWrap = false).size.width }
            // the narrower of the two halves the row's weights share out
            val half = (rowWidthPx - ButtonGroupDefaults.ConnectedSpaceBetween.roundToPx()) / 2
            widest + around <= half
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProgressActionButton(
    action: ProgressAction,
    onAction: (BookDetailsAction) -> Unit,
    shape: Shape,
    modifier: Modifier = Modifier,
    showLabel: Boolean = true,
    maxLines: Int = 1,
) {
    if (showLabel) {
        TonalProgressButton(action = action, onAction = onAction, shape = shape, modifier = modifier) {
            Icon(
                imageVector = action.icon,
                contentDescription = null,
                modifier = Modifier.size(ProgressActionDefaults.IconSize),
            )
            Spacer(modifier = Modifier.width(ProgressActionDefaults.IconSpacing))
            Text(
                text = action.label,
                style = ProgressActionDefaults.labelStyle,
                textAlign = TextAlign.Center,
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis,
            )
        }
    } else {
        Box(modifier = modifier) {
            TooltipBox(
                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
                tooltip = { PlainTooltip { Text(text = action.label) } },
                state = rememberTooltipState(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                TonalProgressButton(
                    action = action,
                    onAction = onAction,
                    shape = shape,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = action.icon,
                        contentDescription = action.label,
                        modifier = Modifier.size(ProgressActionDefaults.IconSize),
                    )
                }
            }
        }
    }
}

@Composable
private fun TonalProgressButton(
    action: ProgressAction,
    onAction: (BookDetailsAction) -> Unit,
    shape: Shape,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    FilledTonalButton(
        onClick = { onAction(action.action) },
        enabled = action.enabled,
        shape = shape,
        contentPadding = ProgressActionDefaults.ContentPadding,
        modifier = modifier.heightIn(min = SecondaryActionHeight),
        content = content,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private object ProgressActionDefaults {
    val ContentPadding = ButtonDefaults.contentPaddingFor(SecondaryActionHeight)
    val IconSize = ButtonDefaults.iconSizeFor(SecondaryActionHeight)
    val IconSpacing = ButtonDefaults.iconSpacingFor(SecondaryActionHeight)

    val labelStyle: TextStyle
        @Composable @ReadOnlyComposable
        get() = MaterialTheme.typography.labelLarge
}
