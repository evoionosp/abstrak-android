package org.evoionosp.abstrak.presentation.settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.domain.download.model.StorageUsage
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.list.AbstrakListItemDefaults
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogPlaceholderDefaults
import org.evoionosp.abstrak.presentation.ui.format.formatStorageSize

/** Until [storage] is measured (null), placeholders the size of typical figures hold their places. */
@Composable
internal fun StorageSpaceSummary(
    storage: StorageUsage?,
    modifier: Modifier = Modifier,
    colors: StorageSpaceBarColors = StorageSpaceBarDefaults.colors(),
) {
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .semantics(mergeDescendants = true) {}
                .padding(AbstrakListItemDefaults.ContentPadding),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.storage_space_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
            )
            if (storage != null) {
                Text(
                    text =
                        stringResource(
                            R.string.storage_space_summary,
                            formatStorageSize(storage.abstrakBytes),
                            formatStorageSize(storage.deviceFreeBytes),
                        ),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                val measuring = stringResource(R.string.storage_space_measuring)
                FigurePlaceholder(
                    sample =
                        stringResource(
                            R.string.storage_space_summary,
                            formatStorageSize(StorageSpaceBarDefaults.SAMPLE_BYTES),
                            formatStorageSize(StorageSpaceBarDefaults.SAMPLE_FREE_BYTES),
                        ),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.placeholder,
                    modifier = Modifier.clearAndSetSemantics { contentDescription = measuring },
                )
            }
        }
        if (storage != null) {
            StorageSpaceBar(storage = storage, colors = colors)
        } else {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(StorageSpaceBarDefaults.Height)
                        .background(colors.placeholder, RoundedCornerShape(StorageSpaceBarDefaults.CornerRadius)),
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StorageLegendItem(
                color = colors.downloads,
                label = stringResource(R.string.storage_space_downloads),
                bytes = storage?.downloadsBytes,
                placeholderColor = colors.placeholder,
            )
            StorageLegendItem(
                color = colors.cache,
                label = stringResource(R.string.storage_space_cache),
                bytes = storage?.cacheBytes,
                placeholderColor = colors.placeholder,
            )
            StorageLegendItem(
                color = colors.free,
                label = stringResource(R.string.storage_space_free),
                bytes = storage?.deviceFreeBytes,
                placeholderColor = colors.placeholder,
            )
        }
    }
}

@Composable
private fun StorageLegendItem(
    color: Color,
    label: String,
    bytes: Long?,
    placeholderColor: Color,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(10.dp).background(color, CircleShape))
        Text(text = label, style = MaterialTheme.typography.bodyMedium)
        if (bytes != null) {
            Text(
                text = formatStorageSize(bytes),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            FigurePlaceholder(
                sample = formatStorageSize(StorageSpaceBarDefaults.SAMPLE_BYTES),
                style = MaterialTheme.typography.bodyMedium,
                color = placeholderColor,
                modifier = Modifier.clearAndSetSemantics {},
            )
        }
    }
}

/** As wide and tall as [sample] in [style], drawn as a bar where a figure still to come goes. */
@Composable
private fun FigurePlaceholder(
    sample: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Text(
        text = sample,
        style = style,
        color = Color.Transparent,
        maxLines = 1,
        modifier =
            modifier.drawBehind {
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
