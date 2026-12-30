package org.evoionosp.abstrak.presentation.designsystem.component.text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.floor
import kotlin.math.min

/**
 * One size for labels shown side by side, so none is smaller than its neighbours: the largest, from [style]'s down to
 * [minSize], at which each of [labels] fits [roomPx] on one line. At [minSize], a label that still doesn't fit is cut
 * short by its text's overflow.
 */
@Composable
fun rememberSharedLabelSize(
    labels: List<String>,
    roomPx: Float,
    style: TextStyle,
    minSize: TextUnit,
): TextUnit {
    // nothing cached: a font that finishes loading measures the labels anew
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val typeface = rememberTypeface(style)
    val size by remember(labels, roomPx, style, minSize, measurer, typeface) {
        derivedStateOf {
            // read here, so the size follows the font once it has loaded, not the one standing in for it
            typeface.value
            sharedSize(labels, roomPx, style, minSize) { label, size ->
                measurer.measure(label, style.copy(fontSize = size.sp), maxLines = 1, softWrap = false).size.width
            }
        }
    }
    return size
}

/** How wide the widest of [labels] is on one line in [style], in pixels, to tell whether they have the room. */
@Composable
fun rememberWidestLabel(
    labels: List<String>,
    style: TextStyle,
): Int {
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val typeface = rememberTypeface(style)
    val width by remember(labels, style, measurer, typeface) {
        derivedStateOf {
            typeface.value
            labels.maxOfOrNull { measurer.measure(it, style, maxLines = 1, softWrap = false).size.width } ?: 0
        }
    }
    return width
}

@Composable
private fun rememberTypeface(style: TextStyle): State<Any> {
    val fontFamilyResolver = LocalFontFamilyResolver.current
    return remember(fontFamilyResolver, style) {
        fontFamilyResolver.resolve(
            fontFamily = style.fontFamily,
            fontWeight = style.fontWeight ?: FontWeight.Normal,
            fontStyle = style.fontStyle ?: FontStyle.Normal,
            fontSynthesis = style.fontSynthesis ?: FontSynthesis.All,
        )
    }
}

private fun sharedSize(
    labels: List<String>,
    roomPx: Float,
    style: TextStyle,
    minSize: TextUnit,
    width: (label: String, size: Float) -> Int,
): TextUnit {
    val full = style.fontSize.value
    val min = minSize.value.coerceAtMost(full)
    if (labels.isEmpty() || !roomPx.isFinite()) return style.fontSize

    fun widest(size: Float): Int = labels.maxOf { width(it, size) }
    var size = (floor(full * min(1f, roomPx / widest(full)) / SIZE_STEP) * SIZE_STEP).coerceIn(min, full)
    while (size > min && widest(size) > roomPx) size = (size - SIZE_STEP).coerceAtLeast(min)
    return size.sp
}

/** This style's size with text at 100 %, in the current density: a floor for labels that never shrink below it. */
@Composable
@ReadOnlyComposable
fun TextStyle.sizeAtDefaultScale(): TextUnit = with(LocalDensity.current) { fontSize.value.dp.toSp() }

private const val SIZE_STEP = 0.25f
