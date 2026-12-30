package org.evoionosp.abstrak.domain.stats.model

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt
import kotlin.math.roundToLong

data class DayListened(
    val date: LocalDate,
    val seconds: Long,
) {
    val minutes: Int get() = (seconds / SECONDS_PER_MINUTE).roundToInt()
}

/** [history] as the stats show it on [today], counted as Audiobookshelf's own page does. */
data class ListeningStats(
    private val history: ListeningHistory,
    val today: LocalDate,
) {
    val itemsFinished: Int get() = history.itemsFinished
    val daysListened: Int get() = history.daysListened
    val minutesListening: Long get() = (history.totalSeconds / SECONDS_PER_MINUTE).roundToLong()

    /** The last seven days, today last. */
    val week: List<DayListened> = (6L downTo 0L).map { day(today.minusDays(it)) }

    /** The day before [week], where a line through the week comes from. */
    val dayBeforeWeek: DayListened = day(today.minusDays(7))
    val weekMinutes: Int = week.sumOf { it.minutes }

    /** The day of [week] with the most listening, the latest of equals; null when none has a minute. */
    val bestDay: DayListened? = week.reversed().maxBy { it.seconds }.takeIf { it.minutes > 0 }

    /** The last year in weeks that start on [firstDay], up to today: [WEEKS_SHOWN] of them, the last one cut short. */
    fun year(firstDay: DayOfWeek): List<List<DayListened>> {
        val daysIntoWeek = Math.floorMod(today.dayOfWeek.value - firstDay.value, DAYS_PER_WEEK)
        val start = today.minusDays(daysIntoWeek + (WEEKS_SHOWN - 1L) * DAYS_PER_WEEK)
        return (0..ChronoUnit.DAYS.between(start, today)).map { day(start.plusDays(it)) }.chunked(DAYS_PER_WEEK)
    }

    private fun day(date: LocalDate) = DayListened(date, history.secondsByDay[date] ?: 0L)

    companion object {
        const val DAYS_PER_WEEK = 7
        const val WEEKS_SHOWN = 53

        /** The most days the stats ever look at: a whole year of weeks. */
        const val DAYS_SHOWN = WEEKS_SHOWN * DAYS_PER_WEEK
    }
}

private const val SECONDS_PER_MINUTE = 60.0
