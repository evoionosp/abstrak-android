package org.evoionosp.abstrak.presentation.ui.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.graphics.shapes.RoundedPolygon
import org.evoionosp.abstrak.presentation.designsystem.component.text.rememberSharedLabelSize
import org.evoionosp.abstrak.presentation.designsystem.component.text.rememberWidestLabel

/** A total and what it counts. A line break in [label] holds only while the cards are side by side. */
internal data class StatFigure(
    val number: String,
    val label: String,
    val icon: ImageVector,
)

/**
 * Three totals, small cards side by side whose numbers share one size, the largest that fits. Where their labels are too
 * wide for that (large text, a narrow window), the cards go one under the other. They make a block of their own, or the
 * top of one that [continuesBelow].
 */
@Composable
internal fun StatFigures(
    figures: List<StatFigure>,
    modifier: Modifier = Modifier,
    continuesBelow: Boolean = false,
) {
    val looks = figureLooks()
    val numberStyle = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold)
    val numbers = figures.map { it.number }
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        val third = (maxWidth - StatsBlockDefaults.Gap * (figures.size - 1)) / figures.size
        val words = figures.flatMap { it.label.split('\n', ' ') }
        val widestWord = with(density) { rememberWidestLabel(words, labelStyle()).toDp() }
        val smallestNumberStyle = numberStyle.copy(fontSize = StatFigureDefaults.MinNumberSize)
        val narrowestNumber = with(density) { rememberWidestLabel(numbers, smallestNumberStyle).toDp() }
        val sideBySide = maxOf(widestWord, narrowestNumber) <= third - StatsBlockDefaults.CardPadding * 2
        val cardWidth = if (sideBySide) third else maxWidth
        val numberRoom = with(density) { (cardWidth - StatsBlockDefaults.CardPadding * 2).toPx() }
        val numberSize = rememberSharedLabelSize(numbers, numberRoom, numberStyle, StatFigureDefaults.MinNumberSize)
        val labelBesideShape = widestWord <= cardWidth - StatsBlockDefaults.CardPadding - StatFigureDefaults.ShapeShown
        if (sideBySide) {
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(StatsBlockDefaults.Gap),
            ) {
                figures.forEachIndexed { index, figure ->
                    val isFirst = index == 0
                    val isLast = index == figures.lastIndex
                    StatFigureCard(
                        figure = figure,
                        look = looks[index],
                        numberStyle = numberStyle.copy(fontSize = numberSize),
                        labelBesideShape = labelBesideShape,
                        shape =
                            StatsBlockDefaults.shape(
                                topStart = isFirst,
                                topEnd = isLast,
                                bottomStart = isFirst && !continuesBelow,
                                bottomEnd = isLast && !continuesBelow,
                            ),
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        labelMinHeight = if (labelBesideShape) StatFigureDefaults.LabelRoomBesideShape else 0.dp,
                    )
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(StatsBlockDefaults.Gap)) {
                figures.forEachIndexed { index, figure ->
                    val isFirst = index == 0
                    val endsBlock = index == figures.lastIndex && !continuesBelow
                    StatFigureCard(
                        figure = figure.copy(label = figure.label.replace('\n', ' ')),
                        look = looks[index],
                        numberStyle = numberStyle.copy(fontSize = numberSize),
                        labelBesideShape = labelBesideShape,
                        shape =
                            StatsBlockDefaults.shape(
                                topStart = isFirst,
                                topEnd = isFirst,
                                bottomStart = endsBlock,
                                bottomEnd = endsBlock,
                            ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

/** The shape in a card's corner. */
private data class FigureLook(
    val shape: RoundedPolygon,
    val color: Color,
    val iconColor: Color,
)

/** By place, so the totals look the same on every page. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun figureLooks(): List<FigureLook> {
    val scheme = MaterialTheme.colorScheme
    return listOf(
        FigureLook(MaterialShapes.Cookie9Sided, scheme.tertiaryContainer, scheme.onTertiaryContainer),
        FigureLook(MaterialShapes.Cookie4Sided, scheme.primaryContainer, scheme.onPrimaryContainer),
        FigureLook(MaterialShapes.Sunny, scheme.primary, scheme.onPrimary),
    )
}

@Composable
private fun labelStyle(): TextStyle = MaterialTheme.typography.bodySmall

/** The shape rises from the card's corner, beside the label or, where that's too narrow, below it. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun StatFigureCard(
    figure: StatFigure,
    look: FigureLook,
    numberStyle: TextStyle,
    labelBesideShape: Boolean,
    shape: Shape,
    modifier: Modifier = Modifier,
    labelMinHeight: Dp = 0.dp,
) {
    Surface(modifier = modifier, shape = shape, color = StatsBlockDefaults.cardColor()) {
        Box(modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
            Box(
                modifier =
                    Modifier
                        .align(Alignment.BottomEnd)
                        .offset(StatFigureDefaults.ShapeOverhang, StatFigureDefaults.ShapeOverhang)
                        .requiredSize(StatFigureDefaults.ShapeSize)
                        .background(look.color, look.shape.toShape()),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = figure.icon,
                    contentDescription = null,
                    tint = look.iconColor,
                    // in the middle of what shows of the shape
                    modifier = Modifier.offset(x = (-6).dp, y = (-6).dp).size(StatFigureDefaults.IconSize),
                )
            }
            val besideShape = StatFigureDefaults.ShapeShown - StatsBlockDefaults.CardPadding
            Column(
                modifier =
                    Modifier.padding(
                        start = StatsBlockDefaults.CardPadding,
                        top = StatFigureDefaults.TextPadding,
                        end = StatsBlockDefaults.CardPadding,
                        bottom =
                            if (labelBesideShape) StatFigureDefaults.TextPadding else StatFigureDefaults.ShapeShown,
                    ),
            ) {
                Text(text = figure.number, style = numberStyle, maxLines = 1, softWrap = false)
                Text(
                    text = figure.label,
                    style = labelStyle(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier =
                        Modifier
                            .heightIn(min = labelMinHeight)
                            .padding(end = if (labelBesideShape) besideShape else 0.dp),
                )
            }
        }
    }
}

private object StatFigureDefaults {
    val ShapeSize = 58.dp

    /** How far the shape runs past the card's corner, which cuts it off. */
    val ShapeOverhang = 17.dp
    val ShapeShown = ShapeSize - ShapeOverhang
    val IconSize = 20.dp
    val TextPadding = 14.dp

    /** As tall as the shape rises beside it, so a label on one line keeps the number clear of the shape. */
    val LabelRoomBesideShape = ShapeShown - TextPadding
    val MinNumberSize = 18.sp
}
