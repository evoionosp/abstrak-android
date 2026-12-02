package org.evoionosp.abstrak.presentation.library.components
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.card.TonalCard
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakSpacing

/** Each card keeps its number and label on one line, growing wider for them, so the cards are all one height. */
@Composable
internal fun LibraryStats(
    booksCount: Int,
    authorsCount: Int,
    hoursCount: Double,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier) {
        val cardModifier = Modifier.widthIn(min = maxWidth * LibraryStatsDefaults.CARD_WIDTH_FRACTION)
        Row(
            modifier =
                Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = AbstrakSpacing.catalog),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StatCard(
                title = stringResource(R.string.library_stats_books),
                value = booksCount.toString(),
                modifier = cardModifier,
            )
            StatCard(
                title = stringResource(R.string.library_stats_authors),
                value = authorsCount.toString(),
                modifier = cardModifier,
            )
            StatCard(
                title = stringResource(R.string.library_stats_hours),
                value = String.format("%.1f", hoursCount),
                modifier = cardModifier,
            )
        }
    }
}

@Composable
private fun StatCard(
    title: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    TonalCard(
        modifier = modifier,
        shape = RoundedCornerShape(26.dp),
        contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

internal object LibraryStatsDefaults {
    /** The narrowest a card gets, as a share of the row's width. */
    const val CARD_WIDTH_FRACTION = 0.35f
}
