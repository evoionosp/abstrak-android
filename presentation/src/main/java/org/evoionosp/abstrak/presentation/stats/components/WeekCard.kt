package org.evoionosp.abstrak.presentation.stats.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.format.TextStyle as NameStyle
import org.evoionosp.abstrak.domain.stats.model.DayListened
import org.evoionosp.abstrak.domain.stats.model.ListeningStats
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.card.TonalCard
import org.evoionosp.abstrak.presentation.designsystem.component.text.rememberSharedLabelSize
import org.evoionosp.abstrak.presentation.designsystem.component.text.sizeAtDefaultScale
import org.evoionosp.abstrak.presentation.ui.format.formatList
import org.evoionosp.abstrak.presentation.ui.stats.StatMinutes
import org.evoionosp.abstrak.presentation.ui.stats.StatsBlockDefaults
import org.evoionosp.abstrak.presentation.ui.stats.StatsColors
import org.evoionosp.abstrak.presentation.ui.stats.StatsDefaults
import org.evoionosp.abstrak.presentation.ui.stats.minutesDescription
import org.evoionosp.abstrak.presentation.ui.stats.statCount

/** The last seven days as one line from edge to edge, with the best of them marked. */
@Composable
internal fun WeekCard(
    stats: ListeningStats,
    modifier: Modifier = Modifier,
    colors: StatsColors = StatsDefaults.colors(),
) {
    TonalCard(modifier = modifier.fillMaxWidth(), shape = StatsBlockDefaults.shape(), color = colors.card) {
        ChartHeading(
            label = stringResource(R.string.stats_last_week),
            color = colors.onCard,
            modifier =
                Modifier.padding(
                    start = StatsBlockDefaults.CardPadding,
                    top = StatsBlockDefaults.CardPadding,
                    end = StatsBlockDefaults.CardPadding,
                ),
        ) {
            StatMinutes(minutes = stats.weekMinutes, color = colors.onCard)
        }
        WeekLine(stats = stats, colors = colors)
    }
}

@Composable
private fun WeekLine(
    stats: ListeningStats,
    colors: StatsColors,
    modifier: Modifier = Modifier,
) {
    val description =
        formatList(
            stats.week.map { day ->
                val name = dayName(day, stats, NameStyle.FULL_STANDALONE)
                stringResource(R.string.stats_chart_entry, name, minutesDescription(day.minutes))
            },
            LocalConfiguration.current.locales[0],
        )
    val names = stats.week.map { dayName(it, stats, NameStyle.SHORT_STANDALONE) }
    val best = stats.bestDay
    val bestMinutes = best?.let { stringResource(R.string.stats_minutes, statCount(it.minutes.toLong())) }
    val labelStyle = MaterialTheme.typography.labelMedium.copy(color = colors.onCard)
    val bubbleStyle =
        MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold, color = colors.accent.onColor)
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier = modifier.fillMaxWidth().semantics { contentDescription = description }) {
        val density = LocalDensity.current
        val pitch = (maxWidth - StatsBlockDefaults.CardPadding * 2) / stats.week.size
        val labelRoom = with(density) { (pitch - WeekLineDefaults.LabelSpacing).toPx() }
        val labelSize = rememberSharedLabelSize(names, labelRoom, labelStyle, WeekLineDefaults.minLabelSize())
        val labelHeight = with(density) { labelStyle.lineHeight.toDp() }
        val bubbleHeight = with(density) { bubbleStyle.lineHeight.toDp() } + WeekLineDefaults.BubblePadding * 2
        val top = bubbleHeight + WeekLineDefaults.BubbleGap
        val labelTop = top + WeekLineDefaults.LineHeight + WeekLineDefaults.LabelGap
        val height = labelTop + labelHeight + WeekLineDefaults.BottomPadding
        Canvas(modifier = Modifier.fillMaxWidth().height(height).clipToBounds()) {
            val margin = StatsBlockDefaults.CardPadding.toPx()
            val most = stats.week.maxOf { it.seconds }.coerceAtLeast(1L)

            fun at(
                index: Int,
                day: DayListened,
            ): Offset {
                val belowTop = 1f - (day.seconds.toFloat() / most).coerceAtMost(1f)
                return Offset(
                    x = margin + pitch.toPx() * (index + 0.5f),
                    y = top.toPx() + WeekLineDefaults.LineHeight.toPx() * belowTop,
                )
            }
            val points = stats.week.mapIndexed(::at)
            val peak = best?.let { points[stats.week.indexOf(it)] }
            // in from the day before, which is off the card, and no further than today
            drawFromStart { drawLine(listOf(at(-1, stats.dayBeforeWeek)) + points, peak, top.toPx(), colors) }
            if (peak != null && bestMinutes != null) {
                val text = measurer.measure(bestMinutes, bubbleStyle, maxLines = 1, softWrap = false)
                val padding = WeekLineDefaults.BubbleSidePadding.toPx()
                val width = text.size.width + padding * 2
                val left = (peak.x - width / 2).coerceAtMost(size.width - margin - width).coerceAtLeast(margin)
                val bubbleTop = peak.y - top.toPx()
                drawFromStart {
                    drawRoundRect(
                        color = colors.accent.color,
                        topLeft = Offset(left, bubbleTop),
                        size = Size(width, bubbleHeight.toPx()),
                        cornerRadius = CornerRadius(bubbleHeight.toPx() / 2),
                    )
                }
                drawTextFromStart(text, Offset(left + padding, bubbleTop + WeekLineDefaults.BubblePadding.toPx()))
            }
            points.forEachIndexed { index, point ->
                val weight = if (point == peak) FontWeight.Bold else labelStyle.fontWeight
                val style = labelStyle.copy(fontSize = labelSize, fontWeight = weight)
                val name = measurer.measure(names[index], style, maxLines = 1, softWrap = false)
                drawTextFromStart(name, Offset(point.x - name.size.width / 2f, labelTop.toPx()))
            }
        }
    }
}

/** The line through [points], what lies under it, and a dot on today, its end, and on [peak]. */
private fun DrawScope.drawLine(
    points: List<Offset>,
    peak: Offset?,
    top: Float,
    colors: StatsColors,
) {
    val today = points.last()
    val line = smoothLine(points)
    val area =
        Path().apply {
            addPath(line)
            lineTo(size.width, today.y)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
    drawIntoCanvas { canvas ->
        canvas.saveLayer(Rect(Offset.Zero, size), Paint())
        val fill = listOf(colors.listening.copy(alpha = 0.55f), colors.listening.copy(alpha = 0f))
        drawPath(area, Brush.verticalGradient(fill, startY = top, endY = size.height))
        // past today there is nothing yet: the fill ends there, softly, behind today's dot
        val fadeEnd = today.x + WeekLineDefaults.FadeWidth.toPx()
        drawRect(
            brush = Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = today.x, endX = fadeEnd),
            topLeft = Offset(today.x, 0f),
            size = Size(size.width - today.x, size.height),
            blendMode = BlendMode.DstIn,
        )
        canvas.restore()
    }
    val stroke = Stroke(width = WeekLineDefaults.LineWidth.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    drawPath(line, colors.listening, style = stroke)
    drawDot(today, colors.listening, WeekLineDefaults.DotRadius.toPx(), colors.card)
    if (peak != null) drawDot(peak, colors.accent.color, WeekLineDefaults.PeakRadius.toPx(), colors.card)
}

private fun DrawScope.drawDot(
    center: Offset,
    color: Color,
    radius: Float,
    ring: Color,
) {
    drawCircle(ring, radius = radius + WeekLineDefaults.DotRing.toPx(), center = center)
    drawCircle(color, radius = radius, center = center)
}

/** Through [points] in order without swinging past any of them: each stretch stays between its two ends. */
internal fun smoothLine(points: List<Offset>): Path {
    val slopes =
        points.indices.map { i ->
            if (i == 0 || i == points.lastIndex) return@map 0f
            val before = (points[i].y - points[i - 1].y) / (points[i].x - points[i - 1].x)
            val after = (points[i + 1].y - points[i].y) / (points[i + 1].x - points[i].x)
            if (before * after <= 0f) 0f else 2f * before * after / (before + after)
        }
    return Path().apply {
        moveTo(points.first().x, points.first().y)
        for (i in 1..points.lastIndex) {
            val from = points[i - 1]
            val to = points[i]
            val third = (to.x - from.x) / 3f
            cubicTo(from.x + third, from.y + slopes[i - 1] * third, to.x - third, to.y - slopes[i] * third, to.x, to.y)
        }
    }
}

@Composable
private fun dayName(
    day: DayListened,
    stats: ListeningStats,
    style: NameStyle,
): String =
    if (day.date == stats.today) {
        stringResource(R.string.stats_today)
    } else {
        day.date.dayOfWeek.getDisplayName(style, LocalConfiguration.current.locales[0])
    }

private object WeekLineDefaults {
    /** The same at every text size: seven days share the width. */
    @Composable
    fun minLabelSize(): TextUnit =
        MaterialTheme.typography.labelMedium
            .copy(fontSize = 10.sp)
            .sizeAtDefaultScale()

    /** From the most listening down to none. */
    val LineHeight = 96.dp
    val LineWidth = 5.dp
    val DotRadius = 6.dp
    val PeakRadius = 8.dp
    val DotRing = 3.dp
    val FadeWidth = 12.dp

    /** From the best day's dot up to the bubble with its minutes. */
    val BubbleGap = 18.dp
    val BubblePadding = 5.dp
    val BubbleSidePadding = 12.dp

    /** From no listening down to the days' names. */
    val LabelGap = 16.dp
    val LabelSpacing = 4.dp
    val BottomPadding = 20.dp
}
