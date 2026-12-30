package org.evoionosp.abstrak.presentation.ui.stats

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import java.time.Instant
import java.time.ZoneId
import org.evoionosp.abstrak.domain.stats.model.ListeningHistory
import org.evoionosp.abstrak.domain.stats.model.ListeningStats

/** [history] as it looks on the date it is where the device is at [nowMillis]. */
@Composable
internal fun rememberListeningStats(
    history: ListeningHistory?,
    nowMillis: Long,
): ListeningStats? {
    val today =
        remember(nowMillis) { Instant.ofEpochMilli(nowMillis).atZone(ZoneId.systemDefault()).toLocalDate() }
    return remember(history, today) { history?.let { ListeningStats(it, today) } }
}
