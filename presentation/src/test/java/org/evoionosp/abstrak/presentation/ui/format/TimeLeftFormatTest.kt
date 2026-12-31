package org.evoionosp.abstrak.presentation.ui.format
import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.junit4.createComposeRule
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A card's time left comes from the plurals, its numbers written as the user's locale writes them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TimeLeftFormatTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `under an hour, the minutes alone, one or more`() {
        assertEquals(listOf("1m left", "45m left", "59m left"), labels(listOf(1L, 45L, 59L)))
    }

    @Test
    fun `an hour or more, the hours and the minutes as two digits, one hour or more`() {
        assertEquals(
            listOf("1h 00m left", "1h 05m left", "2h 00m left", "9h 59m left", "12h 30m left"),
            labels(listOf(60L, 65L, 120L, 599L, 750L)),
        )
    }

    @Test
    fun `the numbers are written in the locale's own digits`() {
        assertEquals(listOf("४५m left", "१h ०५m left"), labels(listOf(45L, 65L), Locale.forLanguageTag("mr")))
    }

    @Test
    fun `a count is written as the locale writes a whole number`() {
        assertEquals("05", formatCount(5L, Locale.US, minimumDigits = 2))
        assertEquals("1,234", formatCount(1_234L, Locale.US))
        assertEquals("1.234", formatCount(1_234L, Locale.GERMANY))
        assertEquals("٠٥", formatCount(5L, Locale.forLanguageTag("ar-EG"), minimumDigits = 2))
    }

    @Test
    fun `tenths are written as the locale writes them, always one decimal`() {
        assertEquals("2,316.4", formatTenths(2_316.44, Locale.US))
        assertEquals("12.0", formatTenths(12.0, Locale.US))
        assertEquals("2.316,4", formatTenths(2_316.44, Locale.GERMANY))
    }

    /** [minutes] as cards word them, under [locale] when given. */
    private fun labels(
        minutes: List<Long>,
        locale: Locale? = null,
    ): List<String> {
        val labels = arrayOfNulls<String>(minutes.size)
        composeRule.setContent {
            val configuration = Configuration(LocalConfiguration.current).apply { locale?.let(::setLocale) }
            CompositionLocalProvider(LocalConfiguration provides configuration) {
                minutes.forEachIndexed { index, left -> labels[index] = timeLeftLabel(left) }
            }
        }
        composeRule.waitForIdle()
        return labels.map { requireNotNull(it) }
    }
}
