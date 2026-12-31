package org.evoionosp.abstrak.presentation.stats.components

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.materialkolor.hct.Hct
import java.time.DayOfWeek
import org.evoionosp.abstrak.domain.stats.model.DayListened
import org.evoionosp.abstrak.presentation.ui.stats.StatsBlockDefaults
import org.evoionosp.abstrak.presentation.ui.stats.StatsDefaults

/** [levels] from few minutes to many, [empty] for a day without listening, and [today] whatever today has. */
@Immutable
internal data class YearColors(
    val empty: Color,
    val levels: List<Color>,
    val today: Color,
) {
    /** The same minutes always have the same color, whatever the other days have; null without any. */
    fun levelOf(day: DayListened): Color? {
        if (day.seconds <= 0L) return null
        val minutes = day.seconds / 60
        return levels[YearDefaults.LevelMinutes.count { minutes >= it }]
    }
}

internal object YearDefaults {
    /** The smallest squares for a whole year on one line, from one to the next. */
    val MinPitch = 10.dp

    /** The space between two squares, their corners, and the dot of a day without listening, as shares of a square. */
    const val GAP_SHARE = 0.17f
    const val CORNER_SHARE = 0.3f
    const val EMPTY_SHARE = 0.44f
    val LineSpacing = 14.dp
    val MonthsGap = 2.dp
    val LegendSquare = 12.dp

    /** The weekdays' letters and the space after them, which grow with the text. */
    val WeekdaysWidth = 16.sp

    /** Every other day, as a line of text is taller than a row. */
    val NamedDays = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY)

    /** From one level to the next: half an hour, an hour, two hours. */
    val LevelMinutes = listOf(30, 60, 120)

    @Composable
    fun colors(): YearColors {
        val scheme = MaterialTheme.colorScheme
        val card = StatsBlockDefaults.cardColor()
        return remember(scheme, card) { colors(scheme, card) }
    }

    /**
     * The levels are tones of the theme's primary, in even steps from the [card]'s own to primary itself, so they are
     * apart in every palette, contrast and theme.
     */
    fun colors(
        scheme: ColorScheme,
        card: Color,
    ): YearColors {
        val from = Hct.fromInt(card.toArgb())
        val to = Hct.fromInt(scheme.primary.toArgb())
        val levels =
            LevelTones.map { Color(Hct.from(to.hue, to.chroma, from.tone + (to.tone - from.tone) * it).toInt()) }
        return YearColors(
            empty = scheme.surface,
            levels = levels,
            today = StatsDefaults.accent(scheme, others = levels + card).color,
        )
    }

    private val LevelTones = listOf(0.28, 0.52, 0.76, 1.0)
}
