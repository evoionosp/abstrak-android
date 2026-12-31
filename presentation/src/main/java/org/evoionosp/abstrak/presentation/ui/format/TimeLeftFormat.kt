package org.evoionosp.abstrak.presentation.ui.format
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import java.text.NumberFormat
import java.util.Locale
import org.evoionosp.abstrak.presentation.R

/** A started book's time left, as its card shows it: "45m left", "1h 05m left", in the locale's own digits. */
@Composable
@ReadOnlyComposable
internal fun timeLeftLabel(minutesLeft: Long): String {
    val locale = LocalConfiguration.current.locales[0]
    val hours = minutesLeft / MINUTES_PER_HOUR
    val minutes = minutesLeft % MINUTES_PER_HOUR
    return if (hours > 0) {
        pluralStringResource(
            R.plurals.card_time_left_hours,
            hours.toQuantity(),
            formatCount(hours, locale),
            formatCount(minutes, locale, minimumDigits = 2),
        )
    } else {
        pluralStringResource(R.plurals.card_time_left_minutes, minutes.toQuantity(), formatCount(minutes, locale))
    }
}

/** [count] as [locale] writes a whole number, with at least [minimumDigits] digits. */
internal fun formatCount(
    count: Long,
    locale: Locale,
    minimumDigits: Int = 1,
): String =
    NumberFormat
        .getIntegerInstance(locale)
        .apply { minimumIntegerDigits = minimumDigits }
        .format(count)

/** [amount] as [locale] writes it, to one decimal. */
internal fun formatTenths(
    amount: Double,
    locale: Locale,
): String =
    NumberFormat
        .getNumberInstance(locale)
        .apply {
            minimumFractionDigits = 1
            maximumFractionDigits = 1
        }.format(amount)

private fun Long.toQuantity(): Int = coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

private const val MINUTES_PER_HOUR = 60L
