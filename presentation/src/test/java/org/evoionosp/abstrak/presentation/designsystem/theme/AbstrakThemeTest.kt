package org.evoionosp.abstrak.presentation.designsystem.theme
import androidx.activity.ComponentActivity
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AbstrakThemeTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `moonless night is MaterialKolor's AMOLED mode, black backgrounds with white text, cards unchanged`() {
        val (scheme, backgrounds) = themed(ThemePreference.DARK, moonlessNight = true)
        val regular = ColorPalette.DEFAULT.colorScheme(isDark = true, ContrastLevel.STANDARD)
        assertEquals(Color.Black, scheme.surface)
        assertEquals(Color.Black, scheme.background)
        assertEquals(Color.White, scheme.onSurface)
        assertEquals(regular.surfaceContainer, scheme.surfaceContainer)
        assertEquals(regular.surfaceContainerHigh, scheme.surfaceContainerHigh)
        assertEquals(AbstrakBackgrounds(Color.Black, Color.Black), backgrounds)
    }

    @Test
    fun `moonless night turns wallpaper colors black and white too`() {
        val (scheme, mode) =
            themedWith {
                AbstrakTheme(themePreference = ThemePreference.DARK, dynamicColor = true, moonlessNight = true, content = it)
            }
        assertEquals(Color.Black, scheme.surface)
        assertEquals(Color.White, scheme.onSurface)
        assertEquals(true, mode.moonlessNight)
    }

    @Test
    fun `without moonless night a dark theme's pages are its own flat surface`() {
        val (scheme, backgrounds) = themed(ThemePreference.DARK, moonlessNight = false)
        assertNotEquals(Color.Black, scheme.surface)
        assertEquals(AbstrakBackgrounds(scheme.surface, scheme.surface), backgrounds)
    }

    @Test
    fun `moonless night leaves a light theme alone`() {
        val (scheme, backgrounds) = themed(ThemePreference.LIGHT, moonlessNight = true)
        assertNotEquals(Color.Black, scheme.surface)
        assertEquals(scheme.surfaceContainerLowest, backgrounds.screenBottom)
    }

    @Test
    fun `colors come from the default palette at standard contrast, not the wallpaper`() {
        val (scheme, mode) = themedWith { AbstrakTheme(themePreference = ThemePreference.LIGHT, content = it) }
        assertEquals(ColorPalette.HYDRANGEA.colorScheme(isDark = false, ContrastLevel.STANDARD).primary, scheme.primary)
        assertEquals(
            AbstrakColorMode(isDark = false, ContrastLevel.STANDARD, moonlessNight = false, settledScheme = mode.settledScheme),
            mode,
        )
    }

    @Test
    fun `the chosen palette and contrast make the scheme`() {
        val (scheme, mode) =
            themedWith {
                AbstrakTheme(
                    themePreference = ThemePreference.DARK,
                    colorPalette = ColorPalette.FERN,
                    contrastLevel = ContrastLevel.HIGH,
                    content = it,
                )
            }
        val expected = ColorPalette.FERN.colorScheme(isDark = true, ContrastLevel.HIGH)
        assertEquals(expected.primary, scheme.primary)
        assertEquals(expected.onSurfaceVariant, scheme.onSurfaceVariant)
        assertEquals(expected.tertiaryContainer, scheme.tertiaryContainer)
        assertEquals(AbstrakColorMode(isDark = true, ContrastLevel.HIGH, moonlessNight = false, settledScheme = expected), mode)
    }

    @Test
    fun `the color mode carries moonless night, and its settled scheme is the black one`() {
        val (scheme, mode) =
            themedWith {
                AbstrakTheme(
                    themePreference = ThemePreference.DARK,
                    contrastLevel = ContrastLevel.MEDIUM,
                    moonlessNight = true,
                    content = it,
                )
            }
        assertEquals(true, mode.moonlessNight)
        assertEquals(ContrastLevel.MEDIUM, mode.contrastLevel)
        assertEquals(Color.Black, mode.settledScheme.surface)
        assertEquals(mode.settledScheme.primary, scheme.primary)
    }

    @Test
    fun `wallpaper colors replace the palette and leave contrast to the system`() {
        val (scheme, mode) =
            themedWith {
                AbstrakTheme(
                    themePreference = ThemePreference.LIGHT,
                    contrastLevel = ContrastLevel.HIGH,
                    dynamicColor = true,
                    content = it,
                )
            }
        assertEquals(ContrastLevel.STANDARD, mode.contrastLevel)
        assertEquals(mode.settledScheme.primary, scheme.primary)
    }

    @Test
    fun `a new palette animates in over the export's 300 ms`() {
        var palette by mutableStateOf(ColorPalette.FERN)
        lateinit var scheme: ColorScheme
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            AbstrakTheme(themePreference = ThemePreference.LIGHT, colorPalette = palette) {
                scheme = MaterialTheme.colorScheme
            }
        }
        composeRule.mainClock.advanceTimeByFrame()
        val fern = ColorPalette.FERN.colorScheme(isDark = false, ContrastLevel.STANDARD).primary
        val hydrangea = ColorPalette.HYDRANGEA.colorScheme(isDark = false, ContrastLevel.STANDARD).primary
        assertEquals(fern, scheme.primary)
        palette = ColorPalette.HYDRANGEA
        Snapshot.sendApplyNotifications()
        composeRule.mainClock.advanceTimeBy(150)
        assertNotEquals(fern, scheme.primary)
        assertNotEquals(hydrangea, scheme.primary)
        composeRule.mainClock.advanceTimeBy(400)
        assertEquals(hydrangea, scheme.primary)
    }

    private fun themedWith(theme: @Composable (content: @Composable () -> Unit) -> Unit): Pair<ColorScheme, AbstrakColorMode> {
        lateinit var themed: Pair<ColorScheme, AbstrakColorMode>
        composeRule.setContent {
            theme {
                themed = MaterialTheme.colorScheme to MaterialTheme.colorMode
            }
        }
        composeRule.waitForIdle()
        return themed
    }

    private fun themed(
        preference: ThemePreference,
        moonlessNight: Boolean,
    ): Pair<ColorScheme, AbstrakBackgrounds> {
        lateinit var themed: Pair<ColorScheme, AbstrakBackgrounds>
        composeRule.setContent {
            AbstrakTheme(themePreference = preference, dynamicColor = false, moonlessNight = moonlessNight) {
                themed = MaterialTheme.colorScheme to MaterialTheme.backgrounds
            }
        }
        composeRule.waitForIdle()
        return themed
    }
}
