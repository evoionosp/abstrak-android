package org.evoionosp.abstrak.presentation.settings.components
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isFinite
import androidx.compose.ui.unit.sp
import kotlin.math.min
import kotlin.math.roundToInt
import org.evoionosp.abstrak.presentation.designsystem.component.text.rememberSharedLabelSize

/**
 * Unselected buttons take the primary container, which stands out from a card in light and dark themes.
 * Every label takes one shared size that fits the row, so none wraps or differs from the others.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun <T> ConnectedChoiceButtons(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val labels = options.map(label)
    val style = MaterialTheme.typography.labelLarge
    val colors =
        ToggleButtonDefaults.colors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            checkedContainerColor = MaterialTheme.colorScheme.primary,
            checkedContentColor = MaterialTheme.colorScheme.onPrimary,
        )
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val room = with(LocalDensity.current) { labelRoomPx(maxWidth, labels.size) }
        val labelStyle =
            style.copy(
                fontSize =
                    rememberSharedLabelSize(
                        labels,
                        room,
                        style,
                        ConnectedChoiceButtonsDefaults.MinLabelFontSize,
                    ),
            )
        val weightSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
        val weights =
            options.map { option ->
                animateFloatAsState(
                    targetValue = if (option == selected) ConnectedChoiceButtonsDefaults.SELECTED_WEIGHT else 1f,
                    animationSpec = weightSpec,
                    label = "choiceWeight",
                )
            }
        ChoiceButtonRow(weights) {
            options.forEachIndexed { index, option ->
                val checked = option == selected
                ToggleButton(
                    checked = checked,
                    onCheckedChange = { onSelect(option) },
                    modifier = Modifier.semantics { role = Role.RadioButton },
                    enabled = enabled,
                    shapes =
                        when (index) {
                            0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                            options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                            else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                        },
                    colors = colors,
                    contentPadding = PaddingValues(horizontal = ConnectedChoiceButtonsDefaults.HorizontalPadding),
                ) {
                    AnimatedVisibility(
                        visible = checked,
                        enter = fadeIn() + expandHorizontally(),
                        exit = fadeOut() + shrinkHorizontally(),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            modifier =
                                Modifier
                                    .padding(end = ToggleButtonDefaults.IconSpacing)
                                    .size(ToggleButtonDefaults.IconSize),
                        )
                    }
                    Text(text = labels[index], style = labelStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ChoiceButtonRow(
    weights: List<State<Float>>,
    content: @Composable () -> Unit,
) {
    Layout(content = content, modifier = Modifier.fillMaxWidth()) { measurables, constraints ->
        val count = measurables.size
        val gapCount = (count - 1).coerceAtLeast(0)
        val preferredGap = ButtonGroupDefaults.ConnectedSpaceBetween.roundToPx()
        val gap =
            if (constraints.hasBoundedWidth && gapCount > 0) {
                preferredGap.coerceAtMost(constraints.maxWidth / gapCount)
            } else {
                preferredGap
            }
        val totalGaps = gap * gapCount
        val childConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val placeables =
            if (constraints.hasBoundedWidth && count > 0) {
                val space = (constraints.maxWidth - totalGaps).coerceAtLeast(0)
                val currentWeights = weights.map { it.value }
                val totalWeight = currentWeights.sum()
                var placedWeight = 0f
                var previousEnd = 0
                measurables.mapIndexed { index, measurable ->
                    placedWeight += currentWeights[index]
                    val end = if (index == count - 1) space else (space * placedWeight / totalWeight).roundToInt()
                    val width = end - previousEnd
                    previousEnd = end
                    measurable.measure(childConstraints.copy(minWidth = width, maxWidth = width))
                }
            } else {
                measurables.map { it.measure(childConstraints) }
            }
        val width = (placeables.sumOf { it.width } + totalGaps).coerceIn(constraints.minWidth, constraints.maxWidth)
        val height = (placeables.maxOfOrNull { it.height } ?: 0).coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(width, height) {
            var x = 0
            placeables.forEach { button ->
                button.placeRelative(x, 0)
                x += button.width + gap
            }
        }
    }
}

/** The room the widest label has in a button, selected (beside its check) or not; infinite in a row of no set width. */
private fun Density.labelRoomPx(
    rowWidth: Dp,
    count: Int,
): Float {
    if (!rowWidth.isFinite) return Float.POSITIVE_INFINITY
    val gaps = ButtonGroupDefaults.ConnectedSpaceBetween * (count - 1)
    val unit = (rowWidth - gaps) / (ConnectedChoiceButtonsDefaults.SELECTED_WEIGHT + count - 1)
    val padding = ConnectedChoiceButtonsDefaults.HorizontalPadding * 2
    val check = ToggleButtonDefaults.IconSize + ToggleButtonDefaults.IconSpacing
    return min(
        (unit - padding).toPx(),
        (unit * ConnectedChoiceButtonsDefaults.SELECTED_WEIGHT - padding - check).toPx(),
    )
}

internal object ConnectedChoiceButtonsDefaults {
    /** How much wider the selected button is than the others, leaving room for its check. */
    const val SELECTED_WEIGHT = 1.35f

    val HorizontalPadding = 8.dp

    /** The smallest the shared label size goes; a label that still doesn't fit is cut short. */
    val MinLabelFontSize = 10.sp
}
