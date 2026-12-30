package org.evoionosp.abstrak.presentation.home.components
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.domain.stats.model.ListeningStats
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.card.TonalCard
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakShapes
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakSpacing
import org.evoionosp.abstrak.presentation.ui.stats.StatMinutes
import org.evoionosp.abstrak.presentation.ui.stats.StatsColors
import org.evoionosp.abstrak.presentation.ui.stats.StatsDefaults

/** The way to the listening stats: how much the user listened in the last seven days, and on which of them. */
@Composable
internal fun StatsCard(
    stats: ListeningStats,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    colors: StatsColors = StatsDefaults.colors(),
) {
    TonalCard(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().padding(horizontal = AbstrakSpacing.catalog),
        shape = AbstrakShapes.card,
        color = colors.card,
        contentPadding = PaddingValues(20.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text(
                        text = stringResource(R.string.stats_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onCard,
                    )
                    StatMinutes(minutes = stats.weekMinutes, color = colors.onCard)
                    Text(
                        text = stringResource(R.string.stats_in_last_week),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onCard,
                    )
                }
                WeekBars(
                    stats = stats,
                    colors = colors,
                    modifier = Modifier.weight(1f).padding(start = 16.dp).height(StatsCardDefaults.WeekHeight),
                )
            }
            Box(
                modifier = Modifier.size(StatsCardDefaults.ArrowSize).background(colors.listening, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
    }
}

/** A bar a day, today's in the accent, at the end of the room the text leaves. With too little of it, there are none. */
@Composable
private fun WeekBars(
    stats: ListeningStats,
    colors: StatsColors,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val days = stats.week
        val pitch = minOf(StatsCardDefaults.BarPitch.toPx(), size.width / days.size)
        if (pitch < StatsCardDefaults.MinBarPitch.toPx()) return@Canvas
        val bar = pitch * StatsCardDefaults.BAR_SHARE
        val most = days.maxOf { it.seconds }.coerceAtLeast(1L)
        days.reversed().forEachIndexed { daysAgo, day ->
            val height = maxOf(size.height * day.seconds / most, StatsCardDefaults.EmptyBarHeight.toPx())
            val fromEnd = pitch * daysAgo
            val left = if (layoutDirection == LayoutDirection.Rtl) fromEnd else size.width - fromEnd - bar
            drawRoundRect(
                color = if (daysAgo == 0) colors.accent.color else colors.listening,
                topLeft = Offset(left, size.height - height),
                size = Size(bar, height),
                cornerRadius = CornerRadius(bar / 2),
            )
        }
    }
}

private object StatsCardDefaults {
    val ArrowSize = 44.dp
    val WeekHeight = 56.dp

    /** From one bar to the next, [BAR_SHARE] of it the bar. */
    val BarPitch = 16.dp
    val MinBarPitch = 8.dp
    const val BAR_SHARE = 0.69f

    /** A day without listening. */
    val EmptyBarHeight = 4.dp
}
