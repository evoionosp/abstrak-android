package org.evoionosp.abstrak.presentation.designsystem.theme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * How [AbstrakTheme] is producing the app's colors right now, for code that generates colors of
 * its own (the player's cover colors) or previews them (the palette picker).
 *
 * @property isDark Whether the app is in its dark theme.
 * @property contrastLevel The contrast generated colors should match: the chosen level, or
 *   standard while the colors come from the wallpaper, which follows the system's contrast.
 * @property moonlessNight Whether the dark theme is in MaterialKolor's AMOLED mode: pure black
 *   backgrounds with pure white text on them.
 * @property settledScheme The scheme the app's colors are animating toward, or showing once
 *   settled. Colors derived from it animate in step with the app's instead of trailing them.
 */
@Immutable
data class AbstrakColorMode(
    val isDark: Boolean,
    val contrastLevel: ContrastLevel,
    val moonlessNight: Boolean,
    val settledScheme: ColorScheme,
)

val LocalAbstrakColorMode =
    staticCompositionLocalOf {
        AbstrakColorMode(
            isDark = false,
            contrastLevel = ContrastLevel.DEFAULT,
            moonlessNight = false,
            settledScheme = ColorPalette.DEFAULT.colorScheme(isDark = false, contrastLevel = ContrastLevel.DEFAULT),
        )
    }

@Suppress("UnusedReceiverParameter")
val MaterialTheme.colorMode: AbstrakColorMode
    @Composable
    @ReadOnlyComposable
    get() = LocalAbstrakColorMode.current
