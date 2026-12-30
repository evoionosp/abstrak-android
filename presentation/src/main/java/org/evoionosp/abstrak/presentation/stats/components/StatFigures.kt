package org.evoionosp.abstrak.presentation.stats.components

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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.TaskAlt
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.graphics.shapes.RoundedPolygon
import org.evoionosp.abstrak.domain.stats.model.ListeningStats
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.text.rememberSharedLabelSize
import org.evoionosp.abstrak.presentation.designsystem.component.text.rememberWidestLabel
import org.evoionosp.abstrak.presentation.ui.stats.statCount

/**
 * The all-time totals, three small cards side by side whose numbers share one size, the largest that fits. Where their
 * labels are too wide for that (large text, a narrow window), the cards go one under the other.
 */
@Composable
internal fun StatFigures(
    stats: ListeningStats,
    modifier: Modifier = Modifier,
) {
    val figures = statFigures(stats)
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
                    StatFigureCard(
                        figure = figure,
                        numberStyle = numberStyle.copy(fontSize = numberSize),
                        labelBesideShape = labelBesideShape,
                        shape = StatsBlockDefaults.shape(topStart = index == 0, topEnd = index == figures.lastIndex),
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(StatsBlockDefaults.Gap)) {
                figures.forEachIndexed { index, figure ->
                    StatFigureCard(
                        figure = figure.copy(label = figure.label.replace('\n', ' ')),
                        numberStyle = numberStyle.copy(fontSize = numberSize),
                        labelBesideShape = labelBesideShape,
                        shape = StatsBlockDefaults.shape(topStart = index == 0, topEnd = index == 0),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

private data class StatFigure(
    val number: String,
    val label: String,
    val icon: ImageVector,
    val shape: RoundedPolygon,
    val color: Color,
    val iconColor: Color,
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun statFigures(stats: ListeningStats): List<StatFigure> {
    val scheme = MaterialTheme.colorScheme
    return listOf(
        StatFigure(
            number = statCount(stats.itemsFinished.toLong()),
            label = stringResource(R.string.stats_items_finished),
            icon = Icons.Rounded.TaskAlt,
            shape = MaterialShapes.Cookie9Sided,
            color = scheme.tertiaryContainer,
            iconColor = scheme.onTertiaryContainer,
        ),
        StatFigure(
            number = statCount(stats.daysListened.toLong()),
            label = stringResource(R.string.stats_days_listened),
            icon = Icons.Rounded.CalendarMonth,
            shape = MaterialShapes.Cookie4Sided,
            color = scheme.primaryContainer,
            iconColor = scheme.onPrimaryContainer,
        ),
        StatFigure(
            number = statCount(stats.minutesListening),
            label = stringResource(R.string.stats_minutes_listening),
            icon = Icons.Rounded.Schedule,
            shape = MaterialShapes.Sunny,
            color = scheme.primary,
            iconColor = scheme.onPrimary,
        ),
    )
}

@Composable
private fun labelStyle(): TextStyle = MaterialTheme.typography.bodySmall

/** The shape rises from the card's corner, beside the label or, where that's too narrow, below it. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun StatFigureCard(
    figure: StatFigure,
    numberStyle: TextStyle,
    labelBesideShape: Boolean,
    shape: Shape,
    modifier: Modifier = Modifier,
) {
    Surface(modifier = modifier, shape = shape, color = StatsBlockDefaults.cardColor()) {
        Box(modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
            Box(
                modifier =
                    Modifier
                        .align(Alignment.BottomEnd)
                        .offset(StatFigureDefaults.ShapeOverhang, StatFigureDefaults.ShapeOverhang)
                        .requiredSize(StatFigureDefaults.ShapeSize)
                        .background(figure.color, figure.shape.toShape()),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = figure.icon,
                    contentDescription = null,
                    tint = figure.iconColor,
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
                    modifier = Modifier.padding(end = if (labelBesideShape) besideShape else 0.dp),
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
    val MinNumberSize = 18.sp
}
