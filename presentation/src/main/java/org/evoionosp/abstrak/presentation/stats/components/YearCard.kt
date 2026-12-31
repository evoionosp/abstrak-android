package org.evoionosp.abstrak.presentation.stats.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle as NameStyle
import java.time.temporal.WeekFields
import org.evoionosp.abstrak.domain.stats.model.DayListened
import org.evoionosp.abstrak.domain.stats.model.ListeningStats
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.card.TonalCard
import org.evoionosp.abstrak.presentation.designsystem.component.text.rememberSharedLabelSize
import org.evoionosp.abstrak.presentation.designsystem.component.text.sizeAtDefaultScale
import org.evoionosp.abstrak.presentation.ui.format.formatList
import org.evoionosp.abstrak.presentation.ui.stats.StatAmount
import org.evoionosp.abstrak.presentation.ui.stats.StatsBlockDefaults
import org.evoionosp.abstrak.presentation.ui.stats.statCount

/** The last year, a square a day in a column a week: the more listening, the stronger its color. */
@Composable
internal fun YearCard(
    stats: ListeningStats,
    modifier: Modifier = Modifier,
    colors: YearColors = YearDefaults.colors(),
) {
    val locale = LocalConfiguration.current.locales[0]
    val weeks = remember(stats, locale) { stats.year(WeekFields.of(locale).firstDayOfWeek) }
    TonalCard(
        modifier = modifier.fillMaxWidth(),
        shape = StatsBlockDefaults.shape(bottomStart = true, bottomEnd = true),
        color = StatsBlockDefaults.cardColor(),
        contentPadding = PaddingValues(StatsBlockDefaults.CardPadding),
    ) {
        ChartHeading(
            label = stringResource(R.string.stats_last_year),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        ) {
            val days = weeks.flatten().daysListened()
            StatAmount(
                amount = daysLabel(days),
                number = statCount(days.toLong()),
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        HeatMap(weeks = weeks, today = stats.today, colors = colors, modifier = Modifier.padding(top = 14.dp))
        HeatMapLegend(colors = colors, modifier = Modifier.padding(top = 16.dp))
    }
}

/** On one line where its squares can be large enough, as on a tablet; else half a year on each of two. */
@Composable
private fun HeatMap(
    weeks: List<List<DayListened>>,
    today: LocalDate,
    colors: YearColors,
    modifier: Modifier = Modifier,
) {
    val locale = LocalConfiguration.current.locales[0]
    val months = weeks.flatten().groupBy { YearMonth.from(it.date) }
    val description =
        formatList(
            months.map { (month, days) ->
                val name = month.month.getDisplayName(NameStyle.FULL_STANDALONE, locale)
                stringResource(R.string.stats_chart_entry, name, daysLabel(days.daysListened()))
            },
            locale,
        )
    BoxWithConstraints(modifier = modifier.fillMaxWidth().semantics { contentDescription = description }) {
        val weekdaysWidth = with(LocalDensity.current) { YearDefaults.WeekdaysWidth.toDp() }
        val room = maxWidth - weekdaysWidth
        val columns = if (room / weeks.size >= YearDefaults.MinPitch) weeks.size else (weeks.size + 1) / 2
        val pitch = room / columns
        val monthNames = months.keys.map { it.month.getDisplayName(NameStyle.SHORT_STANDALONE, locale) }
        // a month is at least four weeks from the next
        val monthRoom = with(LocalDensity.current) { (pitch * 4).toPx() }
        val style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
        val labelStyle =
            style.copy(fontSize = rememberSharedLabelSize(monthNames, monthRoom, style, style.sizeAtDefaultScale()))
        Column(verticalArrangement = Arrangement.spacedBy(YearDefaults.LineSpacing)) {
            listOf(weeks.dropLast(columns), weeks.takeLast(columns)).filter { it.isNotEmpty() }.forEach { line ->
                HeatMapLine(line, today, colors, weekdaysWidth, pitch, labelStyle)
            }
        }
    }
}

/** [weeks] as columns of days, each month's name over the week it starts in. */
@Composable
private fun HeatMapLine(
    weeks: List<List<DayListened>>,
    today: LocalDate,
    colors: YearColors,
    weekdaysWidth: Dp,
    pitch: Dp,
    labelStyle: TextStyle,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    val locale = LocalConfiguration.current.locales[0]
    val monthsHeight = with(LocalDensity.current) { labelStyle.lineHeight.toDp() } + YearDefaults.MonthsGap
    val gap = pitch * YearDefaults.GAP_SHARE
    val height = monthsHeight + pitch * ListeningStats.DAYS_PER_WEEK - gap
    Canvas(modifier = modifier.fillMaxWidth().height(height)) {
        val step = pitch.toPx()
        val square = step - gap.toPx()
        val firstColumn = weekdaysWidth.toPx()
        val firstRow = monthsHeight.toPx()
        drawFromStart {
            weeks.forEachIndexed { column, days ->
                days.forEachIndexed { row, day ->
                    val topLeft = Offset(firstColumn + step * column, firstRow + step * row)
                    val color = if (day.date == today) colors.today else colors.levelOf(day)
                    drawDay(topLeft, square, color, colors.empty)
                }
            }
        }
        weeks.forEachIndexed { column, days ->
            val first = days.firstOrNull { it.date.dayOfMonth == 1 } ?: return@forEachIndexed
            val name = first.date.month.getDisplayName(NameStyle.SHORT_STANDALONE, locale)
            val text = measurer.measure(name, labelStyle, maxLines = 1, softWrap = false)
            val left = (firstColumn + step * column).coerceAtMost(size.width - text.size.width)
            drawTextFromStart(text, Offset(left, 0f))
        }
        weeks.first().forEachIndexed { row, day ->
            if (day.date.dayOfWeek !in YearDefaults.NamedDays) return@forEachIndexed
            val name = day.date.dayOfWeek.getDisplayName(NameStyle.NARROW_STANDALONE, locale)
            val text = measurer.measure(name, labelStyle, maxLines = 1, softWrap = false)
            drawTextFromStart(text, Offset(0f, firstRow + step * row + (square - text.size.height) / 2))
        }
    }
}

/** A square of [color], or a dot of [empty] for a day without listening. */
private fun DrawScope.drawDay(
    topLeft: Offset,
    square: Float,
    color: Color?,
    empty: Color,
) {
    if (color == null) {
        val radius = square * YearDefaults.EMPTY_SHARE / 2
        drawCircle(empty, radius, center = topLeft + Offset(square / 2, square / 2))
    } else {
        drawRoundRect(color, topLeft, Size(square, square), CornerRadius(square * YearDefaults.CORNER_SHARE))
    }
}

/** What the colors mean, for the eyes only: TalkBack reads the chart's own words. */
@Composable
private fun HeatMapLegend(
    colors: YearColors,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier.fillMaxWidth().clearAndSetSemantics {},
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LegendRow {
            LegendSquare(colors.today)
            LegendText(stringResource(R.string.stats_today))
        }
        LegendRow {
            LegendText(stringResource(R.string.stats_less))
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.size(YearDefaults.LegendSquare), contentAlignment = Alignment.Center) {
                    val dot = YearDefaults.LegendSquare * YearDefaults.EMPTY_SHARE
                    Box(Modifier.size(dot).background(colors.empty, CircleShape))
                }
                colors.levels.forEach { LegendSquare(it) }
            }
            LegendText(stringResource(R.string.stats_more))
        }
    }
}

@Composable
private fun LegendRow(content: @Composable () -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

@Composable
private fun LegendText(text: String) {
    Text(text = text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun LegendSquare(color: Color) {
    val corner = YearDefaults.LegendSquare * YearDefaults.CORNER_SHARE
    Box(Modifier.size(YearDefaults.LegendSquare).background(color, RoundedCornerShape(corner)))
}

private fun List<DayListened>.daysListened(): Int = count { it.seconds > 0 }

@Composable
private fun daysLabel(days: Int): String = pluralStringResource(R.plurals.stats_days, days, statCount(days.toLong()))
