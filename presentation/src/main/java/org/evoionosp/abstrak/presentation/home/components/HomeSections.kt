package org.evoionosp.abstrak.presentation.home.components
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.card.TonalCard
import org.evoionosp.abstrak.presentation.designsystem.component.header.SectionHeader
import org.evoionosp.abstrak.presentation.designsystem.component.list.KeepFirstItemInView
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakShapes
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakSpacing
import org.evoionosp.abstrak.presentation.ui.catalog.AudiobookCardPlaceholder
import org.evoionosp.abstrak.presentation.ui.catalog.AudiobookGridCard
import org.evoionosp.abstrak.presentation.ui.catalog.AudiobookGridCardDefaults
import org.evoionosp.abstrak.presentation.ui.catalog.CardSubtitle
import org.evoionosp.abstrak.presentation.ui.catalog.LocalCatalogAvailability
import org.evoionosp.abstrak.presentation.ui.catalog.rememberReservedTitleLines
import org.evoionosp.abstrak.presentation.ui.model.AudiobookUiModel
import org.evoionosp.abstrak.presentation.ui.names.shownNames

/** Home's sections, loading or loaded, one under the other: [HomeSectionsDefaults.SectionGap] apart. */
@Composable
internal fun SectionList(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(bottom = HomeSectionsDefaults.EndPadding),
        verticalArrangement = Arrangement.spacedBy(HomeSectionsDefaults.SectionGap),
        content = content,
    )
}

@Composable
internal fun SectionBlock(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SectionHeader(
            title = title,
            subtitle = subtitle,
            modifier = Modifier.padding(horizontal = AbstrakSpacing.catalog),
        )
        content()
    }
}

/**
 * A shelf of book cards, each showing [subtitle] under its title, all as tall as the shelf's longest title needs. A book
 * that comes to the front shows there while the shelf is at its start.
 */
@Composable
internal fun HorizontalBookRow(
    audiobooks: List<AudiobookUiModel>,
    subtitle: CardSubtitle,
    onBookClick: (AudiobookUiModel) -> Unit,
    modifier: Modifier = Modifier,
) {
    val availability = LocalCatalogAvailability.current
    val names = shownNames()
    val reservedTitleLines =
        rememberReservedTitleLines(audiobooks.map { names.title(it.title) }, HomeSectionsDefaults.CardWidth)
    val listState = rememberLazyListState()
    KeepFirstItemInView(listState, audiobooks.firstOrNull()?.id)
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        state = listState,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(horizontal = AbstrakSpacing.catalog),
    ) {
        items(
            items = audiobooks,
            key = { it.id },
            contentType = { "book" },
        ) { audiobook ->
            AudiobookGridCard(
                audiobook = audiobook,
                subtitle = subtitle,
                onClick = { onBookClick(audiobook) },
                modifier = Modifier.width(HomeSectionsDefaults.CardWidth),
                reservedTitleLines = reservedTitleLines,
                enabled = availability.isPlayable(audiobook),
            )
        }
    }
}

/** Home's shelves while the books load: their titles over the shapes of their cards, read by TalkBack as one. */
@Composable
internal fun ShelvesPlaceholder(modifier: Modifier = Modifier) {
    val loading = stringResource(R.string.catalog_loading)
    SectionList(modifier = modifier.clearAndSetSemantics { contentDescription = loading }) {
        HomeSectionsDefaults.ShelfTitles.forEach { title ->
            SectionBlock(title = stringResource(title)) {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(horizontal = AbstrakSpacing.catalog),
                    userScrollEnabled = false,
                ) {
                    items(count = HomeSectionsDefaults.PLACEHOLDER_CARDS, contentType = { "placeholder" }) {
                        AudiobookCardPlaceholder(modifier = Modifier.width(HomeSectionsDefaults.CardWidth))
                    }
                }
            }
        }
    }
}

@Composable
internal fun PlaceholderSectionCard(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
) {
    TonalCard(
        modifier =
            modifier
                // a book card's space under its text, so the next section is as far from this card as from a shelf
                .padding(bottom = AudiobookGridCardDefaults.BottomPadding)
                .fillMaxWidth()
                .padding(horizontal = AbstrakSpacing.catalog),
        shape = AbstrakShapes.card,
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

internal object HomeSectionsDefaults {
    val CardWidth = 150.dp

    /** From a section to the next one's title: 28 dp from a shelf's last line, with the card's own space under it. */
    val SectionGap = 24.dp

    /** Below the last section, before the list's own padding. */
    val EndPadding = 32.dp

    val ShelfTitles = listOf(R.string.home_continue_listening, R.string.home_recently_added, R.string.home_discover)

    /** More than a shelf shows on the widest screen; only those in view are drawn. */
    const val PLACEHOLDER_CARDS = 12
}
