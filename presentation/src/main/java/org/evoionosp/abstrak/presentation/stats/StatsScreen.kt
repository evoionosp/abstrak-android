package org.evoionosp.abstrak.presentation.stats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.evoionosp.abstrak.domain.stats.model.ListeningHistory
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.header.CollapsingTitleScaffold
import org.evoionosp.abstrak.presentation.stats.components.ListeningFigures
import org.evoionosp.abstrak.presentation.stats.components.WeekCard
import org.evoionosp.abstrak.presentation.stats.components.YearCard
import org.evoionosp.abstrak.presentation.ui.event.ForegroundRefreshEffect
import org.evoionosp.abstrak.presentation.ui.stats.StatsBlockDefaults
import org.evoionosp.abstrak.presentation.ui.stats.rememberListeningStats
import org.evoionosp.abstrak.presentation.ui.time.rememberCurrentTimeMillis

@Composable
fun StatsRoute(
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
    miniTrailPadding: Dp = 0.dp,
    viewModel: StatsViewModel = hiltViewModel(),
) {
    val history by viewModel.history.collectAsStateWithLifecycle()
    ForegroundRefreshEffect(onForeground = viewModel::onForeground)
    StatsScreen(
        history = history,
        nowMillis = rememberCurrentTimeMillis(),
        onBackClick = onBackClick,
        modifier = modifier,
        miniTrailPadding = miniTrailPadding,
    )
}

@Composable
fun StatsScreen(
    history: ListeningHistory?,
    nowMillis: Long,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
    miniTrailPadding: Dp = 0.dp,
) {
    val stats = rememberListeningStats(history, nowMillis)
    CollapsingTitleScaffold(
        title = stringResource(R.string.stats_title),
        onBack = onBackClick,
        modifier = modifier,
        miniTrailPadding = miniTrailPadding,
    ) {
        if (stats != null) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(StatsBlockDefaults.Gap)) {
                    ListeningFigures(stats = stats)
                    WeekCard(stats = stats)
                    YearCard(stats = stats)
                }
            }
        }
    }
}
