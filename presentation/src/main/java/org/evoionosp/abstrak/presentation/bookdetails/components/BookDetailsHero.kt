package org.evoionosp.abstrak.presentation.bookdetails.components

import android.icu.text.ListFormatter
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.bookdetails.BookDetailsUiState
import org.evoionosp.abstrak.presentation.bookdetails.BookInfo
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakShapes
import org.evoionosp.abstrak.presentation.designsystem.theme.extendedColors
import org.evoionosp.abstrak.presentation.ui.book.BookCover
import org.evoionosp.abstrak.presentation.ui.book.BookProgressBar

/** Up to this many narrators are named; more are counted. */
private const val NAMED_NARRATORS = 2

/** The cover, lifted off the glow behind it. */
@Composable
internal fun BookHeroCover(
    audiobook: Audiobook,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    BookCover(
        coverUrl = audiobook.coverUrl,
        title = audiobook.title,
        author = audiobook.author,
        modifier =
            modifier
                .size(size)
                .shadow(elevation = 12.dp, shape = AbstrakShapes.cover)
                .clip(AbstrakShapes.cover),
    )
}

/** Title, subtitle, author, and who reads it. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun BookHeadline(
    audiobook: Audiobook,
    info: BookInfo,
    modifier: Modifier = Modifier,
    textAlign: TextAlign = TextAlign.Center,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = if (textAlign == TextAlign.Center) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        Text(
            text = audiobook.title,
            style = MaterialTheme.typography.headlineSmallEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = textAlign,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        info.subtitle?.let { subtitle ->
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = textAlign,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = audiobook.author,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            textAlign = textAlign,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        narratorsLabel(info.narrators)?.let { narrators ->
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = stringResource(R.string.book_details_read_by, narrators),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = textAlign,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun narratorsLabel(narrators: List<String>): String? =
    when {
        narrators.isEmpty() -> {
            null
        }

        narrators.size <= NAMED_NARRATORS + 1 -> {
            // "A, B, and C" as the language joins a list
            ListFormatter.getInstance().format(narrators)
        }

        else -> {
            stringResource(
                R.string.book_details_more_narrators,
                narrators.take(NAMED_NARRATORS).joinToString(", "),
                narrators.size - NAMED_NARRATORS,
            )
        }
    }

/**
 * How far the listener is: the progress bar, the percent and chapter, and the time left. A book
 * never started shows nothing; a finished one says so.
 */
@Composable
internal fun BookProgressSummary(
    state: BookDetailsUiState,
    modifier: Modifier = Modifier,
) {
    if (!state.hasProgress && !state.isFinished) return
    Column(modifier = modifier) {
        BookProgressBar(progress = state.bookProgress, modifier = Modifier.fillMaxWidth())
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (state.isFinished) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.TaskAlt,
                        contentDescription = null,
                        tint = MaterialTheme.extendedColors.success,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = finishedLabel(state.finishedAtMillis),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                Text(
                    text = progressLabel(state),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                val secondsLeft = state.secondsLeft
                val left = secondsLeft?.let { shortDuration(it) }
                val spokenLeft = secondsLeft?.let { spokenDuration(it) }
                if (left != null && spokenLeft != null) {
                    Spacer(modifier = Modifier.width(12.dp))
                    // "9h 12m left" on screen, "9 hours, 12 minutes left" for TalkBack
                    val description = stringResource(R.string.book_details_time_left, spokenLeft)
                    Text(
                        text = stringResource(R.string.book_details_time_left, left),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.semantics { contentDescription = description },
                    )
                }
            }
        }
    }
}

/** "Finished", and when if known: "Finished · Nov 26, 2026, 3:49 PM", in the device's 12 or 24 hour clock. */
@Composable
private fun finishedLabel(finishedAtMillis: Long?): String {
    val finishedAt = finishedAtMillis ?: return stringResource(R.string.book_details_finished)
    val context = LocalContext.current
    val formatted =
        remember(finishedAt, context) {
            DateUtils.formatDateTime(
                context,
                finishedAt,
                DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH or
                    DateUtils.FORMAT_SHOW_TIME,
            )
        }
    return stringResource(R.string.book_details_finished_on, formatted)
}

@Composable
private fun progressLabel(state: BookDetailsUiState): String {
    // "38%", "38 %" or "٣٨٪", as the locale writes a percentage
    val percent = NumberFormat.getPercentInstance().format(state.bookProgress.toDouble())
    val chapter =
        state.currentChapterIndex.takeIf { it >= 0 && state.chapters.isNotEmpty() }?.let {
            stringResource(R.string.book_details_progress_chapter, it + 1, state.chapters.size)
        }
    return if (chapter == null) percent else stringResource(R.string.book_details_progress_line, percent, chapter)
}

/** A book's length the short way: "34 min", "9h", "9h 12m". Under half a minute has none. */
@Composable
internal fun shortDuration(seconds: Double): String? {
    val (hours, minutes) = bookLength(seconds.roundToInt().toLong()) ?: return null
    return when {
        hours > 0 && minutes > 0 -> stringResource(R.string.book_details_length_short_hours_minutes, hours, minutes)
        hours > 0 -> stringResource(R.string.book_details_length_short_hours, hours)
        else -> stringResource(R.string.book_details_length_short_minutes, minutes)
    }
}

/**
 * A book's length as TalkBack should say it, in the locale's own words: "9 hours, 12 minutes",
 * where the screen shows "9h 12m", which speech engines may read as letters or meters.
 */
@Composable
internal fun spokenDuration(seconds: Double): String? {
    val (hours, minutes) = bookLength(seconds.roundToInt().toLong()) ?: return null
    val locale = LocalConfiguration.current.locales[0]
    return remember(hours, minutes, locale) { spokenLength(hours, minutes, locale) }
}

private fun spokenLength(
    hours: Int,
    minutes: Int,
    locale: Locale,
): String {
    val measures =
        buildList {
            if (hours > 0) add(Measure(hours, MeasureUnit.HOUR))
            if (minutes > 0 || hours == 0) add(Measure(minutes, MeasureUnit.MINUTE))
        }
    return MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.WIDE).formatMeasures(*measures.toTypedArray())
}

/** Whole hours and minutes, to the nearest minute; null under half a minute. */
internal fun bookLength(seconds: Long): Pair<Int, Int>? {
    val totalMinutes = (seconds + 30) / 60
    return if (totalMinutes > 0) (totalMinutes / 60).toInt() to (totalMinutes % 60).toInt() else null
}
