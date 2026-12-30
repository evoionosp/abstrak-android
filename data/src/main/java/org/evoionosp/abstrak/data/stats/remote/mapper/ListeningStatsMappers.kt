package org.evoionosp.abstrak.data.stats.remote.mapper
import java.time.LocalDate
import java.time.format.DateTimeParseException
import kotlin.math.roundToLong
import org.evoionosp.abstrak.data.stats.local.StoredListening
import org.evoionosp.abstrak.data.stats.remote.dto.ListeningStatsDto
import org.evoionosp.abstrak.domain.stats.model.ListeningStats

/** Every day is counted, and the latest are kept, as many as the stats ever show. */
internal fun ListeningStatsDto.toStoredListening(readAtMillis: Long): StoredListening {
    val listened =
        days
            .orEmpty()
            .mapNotNull { (date, seconds) -> date.toLocalDateOrNull()?.let { it to (seconds ?: 0.0).roundToLong() } }
            .filter { (_, seconds) -> seconds > 0 }
    return StoredListening(
        daysListened = listened.size,
        totalSeconds = (totalTime ?: 0.0).roundToLong(),
        secondsByDay = listened.sortedByDescending { it.first }.take(ListeningStats.DAYS_SHOWN).toMap(),
        readAtMillis = readAtMillis,
    )
}

private fun String.toLocalDateOrNull(): LocalDate? =
    try {
        LocalDate.parse(this)
    } catch (_: DateTimeParseException) {
        null
    }
