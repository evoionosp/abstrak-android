package org.evoionosp.abstrak.presentation.library.components
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.ui.stats.StatFigure
import org.evoionosp.abstrak.presentation.ui.stats.StatFigures
import org.evoionosp.abstrak.presentation.ui.stats.statCount
import org.evoionosp.abstrak.presentation.ui.stats.statTenths

/** All that's in the library, as Your Stats shows its totals. */
@Composable
internal fun LibraryStats(
    booksCount: Int,
    authorsCount: Int,
    hoursCount: Double,
    modifier: Modifier = Modifier,
) {
    StatFigures(
        figures =
            listOf(
                StatFigure(
                    number = statCount(booksCount.toLong()),
                    label = stringResource(R.string.library_stats_books),
                    icon = Icons.AutoMirrored.Rounded.MenuBook,
                ),
                StatFigure(
                    number = statCount(authorsCount.toLong()),
                    label = stringResource(R.string.library_stats_authors),
                    icon = Icons.Rounded.People,
                ),
                StatFigure(
                    number = statTenths(hoursCount),
                    label = stringResource(R.string.library_stats_hours),
                    icon = Icons.Rounded.Schedule,
                ),
            ),
        modifier = modifier,
    )
}
