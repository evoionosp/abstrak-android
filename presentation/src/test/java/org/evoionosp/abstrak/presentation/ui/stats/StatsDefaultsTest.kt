package org.evoionosp.abstrak.presentation.ui.stats

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.luminance
import org.evoionosp.abstrak.presentation.designsystem.theme.ColorPalette
import org.evoionosp.abstrak.presentation.designsystem.theme.ContrastLevel
import org.evoionosp.abstrak.presentation.stats.components.YearDefaults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The charts' colors in every look the app offers: each palette, contrast, light, dark and Moonless Night. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StatsDefaultsTest {
    @Test
    fun `the default palette marks today and the best day in its accent, the tertiary container`() {
        listOf(false, true).forEach { isDark ->
            val scheme = ColorPalette.DEFAULT.colorScheme(isDark, ContrastLevel.STANDARD)
            assertEquals(Accent(scheme.tertiaryContainer, scheme.onTertiaryContainer), StatsDefaults.colors(scheme).accent)
            assertEquals(scheme.tertiaryContainer, YearDefaults.colors(scheme, scheme.surfaceContainerHigh).today)
        }
    }

    @Test
    fun `in every look, listening stands out on its card, and the accent from both`() =
        inEveryLook { look, scheme ->
            val colors = StatsDefaults.colors(scheme)
            val (darker, lighter) = listOf(colors.card.luminance(), colors.listening.luminance()).sorted()
            assertTrue("$look: the line on its card", (lighter + 0.05f) / (darker + 0.05f) >= 3f)
            listOf(colors.card, colors.listening).forEach {
                assertTrue("$look: the accent", StatsDefaults.distance(it, colors.accent.color) >= 0.11f)
            }
        }

    @Test
    fun `in every look, the year's levels are told apart, and today from each of them`() =
        inEveryLook { look, scheme ->
            val card = scheme.surfaceContainerHigh
            val colors = YearDefaults.colors(scheme, card)
            (listOf(card) + colors.levels).zipWithNext { weaker, stronger ->
                assertTrue("$look: two levels", StatsDefaults.distance(weaker, stronger) >= 0.05f)
            }
            (listOf(card, colors.empty) + colors.levels).forEach {
                assertTrue("$look: today", StatsDefaults.distance(it, colors.today) >= 0.075f)
            }
        }

    private fun inEveryLook(check: (look: String, scheme: ColorScheme) -> Unit) {
        ColorPalette.entries.forEach { palette ->
            ContrastLevel.entries.forEach { contrast ->
                check("$palette, $contrast, light", palette.colorScheme(isDark = false, contrast))
                check("$palette, $contrast, dark", palette.colorScheme(isDark = true, contrast))
                check("$palette, $contrast, moonless", palette.colorScheme(isDark = true, contrast, isAmoled = true))
            }
        }
    }
}
