package org.evoionosp.abstrak.presentation.bookdetails.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.RemoveDone
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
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

private val ActionHeight = 48.dp

/** Mark finished and Reset: with labels only when both fit whole on one line, else icons alone with tooltips. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ProgressActions(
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
        modifier = modifier.heightIn(min = ActionHeight),
        content = content,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private object ProgressActionDefaults {
    val ContentPadding = ButtonDefaults.contentPaddingFor(ActionHeight)
    val IconSize = ButtonDefaults.iconSizeFor(ActionHeight)
    val IconSpacing = ButtonDefaults.iconSpacingFor(ActionHeight)

    val labelStyle: TextStyle
        @Composable @ReadOnlyComposable
        get() = MaterialTheme.typography.labelLarge
}
