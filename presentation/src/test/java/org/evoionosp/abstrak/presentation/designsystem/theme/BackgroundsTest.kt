package org.evoionosp.abstrak.presentation.designsystem.theme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test

class BackgroundsTest {
    private val light = lightColorScheme()
    private val dark = darkColorScheme()

    @Test
    fun `a light theme's pages fade to its brightest container`() {
        assertEquals(
            AbstrakBackgrounds(screenTop = light.surface, screenBottom = light.surfaceContainerLowest),
            abstrakBackgrounds(light, darkTheme = false),
        )
    }

    @Test
    fun `a dark theme's pages are flat surface, the player's color`() {
        assertEquals(
            AbstrakBackgrounds(screenTop = dark.surface, screenBottom = dark.surface),
            abstrakBackgrounds(dark, darkTheme = true),
        )
    }

    @Test
    fun `moonless night's black surface turns every dark page black`() {
        val backgrounds = abstrakBackgrounds(dark.amoled(), darkTheme = true)
        assertEquals(AbstrakBackgrounds(Color.Black, Color.Black), backgrounds)
    }

    @Test
    fun `amoled turns the background and surface black and the content on them white, and nothing else`() {
        val expected = dark.copy(background = Color.Black, surface = Color.Black, onBackground = Color.White, onSurface = Color.White)
        assertEquals(expected.toString(), dark.amoled().toString())
    }

    @Test
    fun `amoled gives a scheme MaterialKolor didn't generate the colors its AMOLED mode gives its own`() {
        ColorPalette.entries.forEach { palette ->
            ContrastLevel.entries.forEach { level ->
                assertEquals(
                    "$palette $level",
                    palette.colorScheme(isDark = true, level, isAmoled = true).toString(),
                    palette.colorScheme(isDark = true, level).amoled().toString(),
                )
            }
        }
    }
}
