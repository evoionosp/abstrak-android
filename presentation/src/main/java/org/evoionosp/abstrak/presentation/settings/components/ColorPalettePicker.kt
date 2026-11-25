package org.evoionosp.abstrak.presentation.settings.components
import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.button.SegmentedChoiceRow
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakSpacing
import org.evoionosp.abstrak.presentation.designsystem.theme.COLOR_SCHEME_ANIMATION_MILLIS
import org.evoionosp.abstrak.presentation.designsystem.theme.ColorPalette
import org.evoionosp.abstrak.presentation.designsystem.theme.ContrastLevel
import org.evoionosp.abstrak.presentation.designsystem.theme.PaletteSwatch

/**
 * Picks the app's color palette and contrast. Each palette shows as a swatch of the colors it
 * would apply, in the current light or dark mode at [contrastLevel], so changing the contrast
 * changes every swatch along with the app. [enabled] is off while the colors come from the
 * wallpaper instead.
 */
@Composable
internal fun ColorPalettePicker(
    selected: ColorPalette,
    contrastLevel: ContrastLevel,
    isDark: Boolean,
    enabled: Boolean,
    onPaletteSelect: (ColorPalette) -> Unit,
    onContrastSelect: (ContrastLevel) -> Unit,
    modifier: Modifier = Modifier,
) {
    val contrastLabels = ContrastLevel.entries.associateWith { stringResource(it.labelRes) }
    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = AbstrakSpacing.item),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        LazyRow(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .selectableGroup()
                    .alpha(if (enabled) 1f else ColorPalettePickerDefaults.DISABLED_ALPHA),
            contentPadding =
                PaddingValues(
                    horizontal =
                        AbstrakSpacing.content - ColorPalettePickerDefaults.OptionPadding,
                ),
            horizontalArrangement =
                Arrangement.spacedBy(
                    ColorPalettePickerDefaults.OptionSpacing,
                    Alignment.CenterHorizontally,
                ),
        ) {
            items(ColorPalette.entries, key = { it.name }) { palette ->
                PaletteOption(
                    palette = palette,
                    swatch = remember(palette, isDark, contrastLevel) { palette.swatch(isDark, contrastLevel) },
                    selected = palette == selected,
                    enabled = enabled,
                    onClick = { onPaletteSelect(palette) },
                )
            }
        }
        Column(
            modifier = Modifier.padding(horizontal = AbstrakSpacing.content),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.contrast_level),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.alpha(if (enabled) 1f else ColorPalettePickerDefaults.DISABLED_ALPHA),
            )
            SegmentedChoiceRow(
                options = ContrastLevel.entries,
                isSelected = { it == contrastLevel },
                onSelect = onContrastSelect,
                label = contrastLabels::getValue,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * One palette: a circle with its primary color over its secondary and tertiary containers, ringed,
 * and its name. The selected one gets a heavier ring and a check in the middle.
 */
@Composable
private fun PaletteOption(
    palette: ColorPalette,
    swatch: PaletteSwatch,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val selection = animateFloatAsState(targetValue = if (selected) 1f else 0f, label = "paletteSelection")
    val primary = animateColorAsState(swatch.primary, tween(COLOR_SCHEME_ANIMATION_MILLIS), label = "palettePrimary")
    val secondary =
        animateColorAsState(swatch.secondaryContainer, tween(COLOR_SCHEME_ANIMATION_MILLIS), label = "paletteSecondary")
    val tertiary =
        animateColorAsState(swatch.tertiaryContainer, tween(COLOR_SCHEME_ANIMATION_MILLIS), label = "paletteTertiary")
    val ringColor = MaterialTheme.colorScheme.outline
    val selectedColor = MaterialTheme.colorScheme.onSurface
    Column(
        modifier =
            modifier
                .clip(MaterialTheme.shapes.large)
                .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
                .padding(ColorPalettePickerDefaults.OptionPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .size(ColorPalettePickerDefaults.OptionSize)
                    .drawBehind {
                        drawSwatch(primary.value, secondary.value, tertiary.value)
                        drawRing(selection.value, ringColor, selectedColor)
                    },
            contentAlignment = Alignment.Center,
        ) {
            CheckBadge(
                selection = selection,
                color = selectedColor,
                checkColor = MaterialTheme.colorScheme.inversePrimary,
            )
        }
        Text(
            text = stringResource(palette.labelRes),
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The check on the selected swatch; it grows in with [selection] and shrinks away without it. */
@Composable
private fun CheckBadge(
    selection: State<Float>,
    color: Color,
    checkColor: Color,
) {
    Box(
        modifier =
            Modifier
                .size(ColorPalettePickerDefaults.BadgeSize)
                .graphicsLayer {
                    alpha = selection.value
                    scaleX = selection.value
                    scaleY = selection.value
                }.background(color, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.Check,
            contentDescription = null,
            tint = checkColor,
            modifier = Modifier.size(ColorPalettePickerDefaults.CheckSize),
        )
    }
}

/** The swatch inside the ring: primary across the top half, secondary and tertiary containers below. */
private fun DrawScope.drawSwatch(
    primary: Color,
    secondaryContainer: Color,
    tertiaryContainer: Color,
) {
    val inset = (ColorPalettePickerDefaults.SelectedRingWidth + ColorPalettePickerDefaults.RingGap).toPx()
    val diameter = size.minDimension - 2 * inset
    val topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
    val arcSize = Size(diameter, diameter)
    drawCircle(color = secondaryContainer, radius = diameter / 2f)
    drawArc(color = primary, startAngle = 180f, sweepAngle = 180f, useCenter = true, topLeft = topLeft, size = arcSize)
    drawArc(
        color = tertiaryContainer,
        startAngle = 0f,
        sweepAngle = 90f,
        useCenter = true,
        topLeft = topLeft,
        size = arcSize,
    )
}

/** A thin outline ring, thickening and darkening into the selected ring as [selection] goes to 1. */
private fun DrawScope.drawRing(
    selection: Float,
    ringColor: Color,
    selectedColor: Color,
) {
    val thin = ColorPalettePickerDefaults.RingWidth.toPx()
    val thick = ColorPalettePickerDefaults.SelectedRingWidth.toPx()
    val width = thin + (thick - thin) * selection
    drawCircle(
        color = lerp(ringColor, selectedColor, selection),
        radius = (size.minDimension - width) / 2f,
        style = Stroke(width = width),
    )
}

internal object ColorPalettePickerDefaults {
    val OptionSize = 62.dp
    val RingWidth = 1.5.dp
    val SelectedRingWidth = 3.dp
    val RingGap = 4.dp
    val BadgeSize = 22.dp
    val CheckSize = 16.dp
    val OptionSpacing = 12.dp
    val OptionPadding = 6.dp
    const val DISABLED_ALPHA = 0.38f
}

@get:StringRes
internal val ColorPalette.labelRes: Int
    get() =
        when (this) {
            ColorPalette.HYDRANGEA -> R.string.color_palette_hydrangea
            ColorPalette.FERN -> R.string.color_palette_fern
        }

@get:StringRes
internal val ContrastLevel.labelRes: Int
    get() =
        when (this) {
            ContrastLevel.REDUCED -> R.string.contrast_reduced
            ContrastLevel.STANDARD -> R.string.contrast_standard
            ContrastLevel.MEDIUM -> R.string.contrast_medium
            ContrastLevel.HIGH -> R.string.contrast_high
        }
