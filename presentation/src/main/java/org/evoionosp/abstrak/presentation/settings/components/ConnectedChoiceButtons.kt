package org.evoionosp.abstrak.presentation.settings.components
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isFinite
import androidx.compose.ui.unit.sp
import kotlin.math.floor
import kotlin.math.min

/**
 * A Material 3 Expressive connected button group for picking one of a few options: joined buttons
 * with rounded outer ends. The selected one morphs into a primary pill with a check, the others
 * take the primary container, a lighter or darker tone of the same hue that stands out from a card
 * in light and dark themes alike. The selected button widens to make room for its check, and every label takes one
 * shared size that fits the row, so none breaks over two lines or differs from the others.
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
        val labelStyle = style.copy(fontSize = rememberSharedLabelSize(labels, maxWidth, style))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        ) {
            options.forEachIndexed { index, option ->
                val checked = option == selected
                val weight by animateFloatAsState(
                    targetValue = if (checked) ConnectedChoiceButtonsDefaults.SELECTED_WEIGHT else 1f,
                    animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                    label = "choiceWeight",
                )
                ToggleButton(
                    checked = checked,
                    onCheckedChange = { onSelect(option) },
                    modifier = Modifier.weight(weight).semantics { role = Role.RadioButton },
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

/**
 * The largest label size, up to [style]'s, at which the widest label fits both an unselected
 * button and the wider selected one beside its check, for a row [rowWidth] wide.
 */
@Composable
private fun rememberSharedLabelSize(
    labels: List<String>,
    rowWidth: Dp,
    style: TextStyle,
): TextUnit {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(labels, rowWidth, style, density) {
        if (labels.isEmpty() || !rowWidth.isFinite) return@remember style.fontSize
        with(density) {
            val gaps = ButtonGroupDefaults.ConnectedSpaceBetween * (labels.size - 1)
            val unit = (rowWidth - gaps) / (ConnectedChoiceButtonsDefaults.SELECTED_WEIGHT + labels.size - 1)
            val padding = ConnectedChoiceButtonsDefaults.HorizontalPadding * 2
            val check = ToggleButtonDefaults.IconSize + ToggleButtonDefaults.IconSpacing
            val room =
                min(
                    (unit - padding).toPx(),
                    (unit * ConnectedChoiceButtonsDefaults.SELECTED_WEIGHT - padding - check).toPx(),
                )

            fun widest(size: TextUnit): Int =
                labels.maxOf {
                    measurer
                        .measure(
                            it,
                            style.copy(fontSize = size),
                            maxLines = 1,
                            softWrap = false,
                        ).size.width
                }
            val full = style.fontSize.value
            val min = ConnectedChoiceButtonsDefaults.MinLabelFontSize.value
            var size =
                (
                    floor(
                        full * min(1f, room / widest(style.fontSize)) / SIZE_STEP,
                    ) * SIZE_STEP
                ).coerceIn(min, full)
            while (size > min && widest(size.sp) > room) size -= SIZE_STEP
            size.sp
        }
    }
}

private const val SIZE_STEP = 0.25f

internal object ConnectedChoiceButtonsDefaults {
    /** How much wider the selected button is than the others, leaving room for its check. */
    const val SELECTED_WEIGHT = 1.35f

    val HorizontalPadding = 8.dp

    /** The smallest the shared label size goes; a label that still doesn't fit is cut short. */
    val MinLabelFontSize = 10.sp
}
