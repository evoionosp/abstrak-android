package org.evoionosp.abstrak.presentation.ui.catalog
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp

/** A book card's shape while the books load: its cover, and bars where its two title lines and author go. */
@Composable
internal fun AudiobookCardPlaceholder(modifier: Modifier = Modifier) {
    val color = CatalogPlaceholderDefaults.color()
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(4.dp))
                    .background(color),
        )
        Column(
            modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Column {
                LinePlaceholder(MaterialTheme.typography.bodyMedium, widthFraction = 0.9f, color = color)
                LinePlaceholder(MaterialTheme.typography.bodyMedium, widthFraction = 0.6f, color = color)
            }
            LinePlaceholder(MaterialTheme.typography.bodySmall, widthFraction = 0.5f, color = color)
        }
    }
}

/** A book row's shape while the books load: its cover, and bars where its title, author and detail go. */
@Composable
internal fun AudiobookRowPlaceholder(modifier: Modifier = Modifier) {
    val color = CatalogPlaceholderDefaults.color()
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = AudiobookListRowDefaults.Height),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier =
                Modifier
                    .height(AudiobookListRowDefaults.Height)
                    .aspectRatio(AudiobookListRowDefaults.COVER_ASPECT_RATIO)
                    .background(color),
        )
        Column(modifier = Modifier.weight(1f)) {
            LinePlaceholder(MaterialTheme.typography.titleMedium, widthFraction = 0.8f, color = color)
            LinePlaceholder(MaterialTheme.typography.bodyMedium, widthFraction = 0.5f, color = color)
            LinePlaceholder(MaterialTheme.typography.labelMedium, widthFraction = 0.3f, color = color)
        }
    }
}

/** As tall as a line of [style], at any text size, with a bar drawn through its middle. */
@Composable
internal fun LinePlaceholder(
    style: TextStyle,
    widthFraction: Float,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Text(
        text = "",
        style = style,
        modifier =
            modifier.fillMaxWidth(widthFraction).drawBehind {
                val barHeight = size.height * CatalogPlaceholderDefaults.BAR_HEIGHT_FRACTION
                drawRoundRect(
                    color = color,
                    topLeft = Offset(0f, (size.height - barHeight) / 2f),
                    size = Size(size.width, barHeight),
                    cornerRadius = CornerRadius(barHeight / 2f),
                )
            },
    )
}

internal object CatalogPlaceholderDefaults {
    const val BAR_HEIGHT_FRACTION = 0.6f

    @Composable
    fun color(): Color = MaterialTheme.colorScheme.surfaceContainerHigh
}
