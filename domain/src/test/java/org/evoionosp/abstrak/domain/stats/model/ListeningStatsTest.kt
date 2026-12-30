package org.evoionosp.abstrak.domain.stats.model

import java.time.DayOfWeek
import java.time.LocalDate
import org.evoionosp.abstrak.domain.testing.testListeningHistory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ListeningStatsTest {
    private val tuesday = LocalDate.of(2026, 12, 29)

    @Test
    fun `the week is the last seven days, today last, with the days not listened to in their places`() {
        val stats =
            ListeningStats(
                testListeningHistory(
                    tuesday to 84,
                    tuesday.minusDays(2) to 118,
                    tuesday.minusDays(6) to 48,
                    tuesday.minusDays(7) to 47,
                    tuesday.plusDays(1) to 10,
                ),
                tuesday,
            )
        assertEquals((6L downTo 0L).map { tuesday.minusDays(it) }, stats.week.map { it.date })
        assertEquals(listOf(48, 0, 0, 0, 118, 0, 84), stats.week.map { it.minutes })
        assertEquals(250, stats.weekMinutes)
        assertEquals(DayListened(tuesday.minusDays(7), 47 * 60L), stats.dayBeforeWeek)
    }

    @Test
    fun `minutes are rounded as Audiobookshelf's own page rounds them, a day at a time`() {
        val history =
            testListeningHistory().copy(
                totalSeconds = 89L,
                secondsByDay = mapOf(tuesday to 90L, tuesday.minusDays(1) to 89L, tuesday.minusDays(2) to 29L),
            )
        val stats = ListeningStats(history, tuesday)
        assertEquals(listOf(0, 1, 2), stats.week.takeLast(3).map { it.minutes })
        assertEquals(3, stats.weekMinutes)
        assertEquals(1L, stats.minutesListening)
    }

    @Test
    fun `the best day has the most listening, the latest of equals, and is none without a minute`() {
        fun bestDay(vararg minutes: Pair<LocalDate, Long>) = ListeningStats(testListeningHistory(*minutes), tuesday).bestDay?.date
        assertEquals(tuesday.minusDays(3), bestDay(tuesday to 84, tuesday.minusDays(3) to 142, tuesday.minusDays(4) to 37))
        assertEquals(tuesday.minusDays(1), bestDay(tuesday.minusDays(1) to 60, tuesday.minusDays(5) to 60))
        assertNull(bestDay(tuesday.minusDays(7) to 60))
        val seconds = testListeningHistory().copy(secondsByDay = mapOf(tuesday to 20L))
        assertNull(ListeningStats(seconds, tuesday).bestDay)
    }

    @Test
    fun `the year is 53 weeks from the week's first day, the last one up to today`() {
        val stats = ListeningStats(testListeningHistory(tuesday to 84, LocalDate.of(2025, 12, 28) to 5), tuesday)
        val fromSunday = stats.year(DayOfWeek.SUNDAY)
        assertEquals(ListeningStats.WEEKS_SHOWN, fromSunday.size)
        assertEquals(DayListened(LocalDate.of(2025, 12, 28), 5 * 60L), fromSunday.first().first())
        assertEquals((27..29).map { LocalDate.of(2026, 12, it) }, fromSunday.last().map { it.date })
        assertEquals(84, fromSunday.last().last().minutes)
        val fromMonday = stats.year(DayOfWeek.MONDAY)
        assertEquals(ListeningStats.WEEKS_SHOWN, fromMonday.size)
        assertEquals(LocalDate.of(2025, 12, 29), fromMonday.first().first().date)
        assertEquals((28..29).map { LocalDate.of(2026, 12, it) }, fromMonday.last().map { it.date })
        // today opens its week, or closes it
        assertEquals(listOf(tuesday), stats.year(DayOfWeek.TUESDAY).last().map { it.date })
        assertEquals(ListeningStats.DAYS_SHOWN, stats.year(DayOfWeek.WEDNESDAY).flatten().size)
    }
}
