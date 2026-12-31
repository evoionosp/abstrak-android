package org.evoionosp.abstrak.presentation.stats.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.evoionosp.abstrak.domain.stats.model.ListeningStats
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.ui.stats.StatFigure
import org.evoionosp.abstrak.presentation.ui.stats.StatFigures
import org.evoionosp.abstrak.presentation.ui.stats.statCount

/** The all-time totals, the top of the page's block. */
@Composable
internal fun ListeningFigures(
    stats: ListeningStats,
    modifier: Modifier = Modifier,
) {
    StatFigures(
        figures =
            listOf(
                StatFigure(
                    number = statCount(stats.itemsFinished.toLong()),
                    label = stringResource(R.string.stats_items_finished),
                    icon = Icons.Rounded.TaskAlt,
                ),
                StatFigure(
                    number = statCount(stats.daysListened.toLong()),
                    label = stringResource(R.string.stats_days_listened),
                    icon = Icons.Rounded.CalendarMonth,
                ),
                StatFigure(
                    number = statCount(stats.minutesListening),
                    label = stringResource(R.string.stats_minutes_listening),
                    icon = Icons.Rounded.Schedule,
                ),
            ),
        modifier = modifier,
        continuesBelow = true,
    )
}
