package org.evoionosp.abstrak.presentation.ui.catalog
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.presentation.designsystem.theme.hyphenated
import org.evoionosp.abstrak.presentation.ui.book.BookCover
import org.evoionosp.abstrak.presentation.ui.format.timeLeftLabel
import org.evoionosp.abstrak.presentation.ui.model.AudiobookUiModel
import org.evoionosp.abstrak.presentation.ui.names.shownNames

/** What a book card shows under its title. A shelf or grid picks it for all its cards, never book by book. */
internal enum class CardSubtitle {
    /** The time left, for a shelf of books in progress; a book without it shows its author. */
    TimeLeft,

    /** The author, whether the book is started or not. */
    Author,
}

/**
 * A book's cover, its title in one or two lines, and [subtitle] right under the title. In a shelf, the text is as
 * tall as [reservedTitleLines] title lines and the subtitle (see [rememberReservedTitleLines]): a shorter title leaves
 * the rest free below its subtitle.
 */
@Composable
internal fun AudiobookGridCard(
    audiobook: AudiobookUiModel,
    subtitle: CardSubtitle,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    coverAspectRatio: Float = 1f,
    reservedTitleLines: Int = 1,
    enabled: Boolean = true,
) {
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onClick)
                .alpha(if (enabled) 1f else UnsupportedBookDefaults.CONTENT_ALPHA),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(coverAspectRatio)
                        .clip(RoundedCornerShape(4.dp)),
            ) {
                BookCover(
                    coverUrl = audiobook.coverUrl,
                    title = audiobook.title,
                    author = audiobook.author,
                    modifier = Modifier.fillMaxSize(),
                    colorFilter = if (enabled) null else UnsupportedBookDefaults.CoverFilter,
                )
            }
            Box(modifier = Modifier.fillMaxWidth().padding(bottom = AudiobookGridCardDefaults.BottomPadding)) {
                val titleLines = reservedTitleLines.coerceIn(1, AudiobookGridCardDefaults.TITLE_MAX_LINES)
                if (titleLines > 1) {
                    // the shelf's lines in the text's own styles, to match at any font and size; never drawn or read
                    CardText(
                        title = List(titleLines) { "H" }.joinToString("\n"),
                        subtitle = "H",
                        modifier = Modifier.clearAndSetSemantics {}.drawWithContent {},
                    )
                }
                val minutesLeft = audiobook.minutesLeft
                val names = shownNames()
                CardText(
                    title = names.title(audiobook.title),
                    subtitle =
                        if (subtitle == CardSubtitle.TimeLeft && minutesLeft != null) {
                            timeLeftLabel(minutesLeft)
                        } else {
                            names.author(audiobook.author)
                        },
                )
            }
        }
    }
}

@Composable
private fun CardText(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = title,
            style = AudiobookGridCardDefaults.titleStyle(),
            overflow = TextOverflow.Ellipsis,
            maxLines = AudiobookGridCardDefaults.TITLE_MAX_LINES,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            overflow = TextOverflow.Ellipsis,
            maxLines = 1,
        )
    }
}

/**
 * The title lines a shelf's cards hold, [cardWidth] wide: two when any of [titles] wraps, the ones out of view
 * included, else one, so the shelf keeps one height as it scrolls. The titles are measured as the cards draw them,
 * and again when the font changes: a downloadable font (Montserrat) replacing its fallback can wrap a title.
 */
@Composable
internal fun rememberReservedTitleLines(
    titles: List<String>,
    cardWidth: Dp,
): Int {
    val style = AudiobookGridCardDefaults.titleStyle()
    val maxWidth = with(LocalDensity.current) { cardWidth.roundToPx() }
    // nothing to cache: each title is measured once per change
    val textMeasurer = rememberTextMeasurer(cacheSize = 0)
    val fontFamilyResolver = LocalFontFamilyResolver.current
    val typeface =
        remember(fontFamilyResolver, style) {
            fontFamilyResolver.resolve(
                fontFamily = style.fontFamily,
                fontWeight = style.fontWeight ?: FontWeight.Normal,
                fontStyle = style.fontStyle ?: FontStyle.Normal,
                fontSynthesis = style.fontSynthesis ?: FontSynthesis.All,
            )
        }
    val lines by remember(titles, style, maxWidth, textMeasurer, typeface) {
        derivedStateOf {
            // read here, so a font that finishes loading measures the titles again
            typeface.value
            val wraps =
                titles.any { title ->
                    textMeasurer
                        .measure(
                            text = title,
                            style = style,
                            overflow = TextOverflow.Ellipsis,
                            maxLines = AudiobookGridCardDefaults.TITLE_MAX_LINES,
                            constraints = Constraints(maxWidth = maxWidth),
                        ).lineCount > 1
                }
            if (wraps) AudiobookGridCardDefaults.TITLE_MAX_LINES else 1
        }
    }
    return lines
}

internal object AudiobookGridCardDefaults {
    const val TITLE_MAX_LINES = 2

    /** Below the card's text. */
    val BottomPadding = 4.dp

    @Composable
    fun titleStyle(): TextStyle =
        MaterialTheme.typography.bodyMedium
            .copy(fontWeight = FontWeight.SemiBold)
            .hyphenated()
}
