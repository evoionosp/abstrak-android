package org.evoionosp.abstrak.presentation.designsystem.theme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * How [AbstrakTheme] produces colors right now. [contrastLevel] is standard while the colors come from the
 * wallpaper; [settledScheme] is the scheme the app's colors animate toward, so derived colors keep in step.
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
