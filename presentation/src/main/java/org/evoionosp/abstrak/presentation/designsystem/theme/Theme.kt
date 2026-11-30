package org.evoionosp.abstrak.presentation.designsystem.theme
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.materialkolor.material3.ktx.animateColorScheme

/** How long the app's colors take to move to a new palette or contrast, as the MaterialKolor export animates them. */
internal const val COLOR_SCHEME_ANIMATION_MILLIS = 300

@ChecksSdkIntAtLeast(api = Build.VERSION_CODES.S)
fun isDynamicColorSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

@Composable
fun AbstrakTheme(
    themePreference: ThemePreference = ThemePreference.SYSTEM,
    colorPalette: ColorPalette = ColorPalette.DEFAULT,
    contrastLevel: ContrastLevel = ContrastLevel.DEFAULT,
    dynamicColor: Boolean = false,
    moonlessNight: Boolean = false,
    animateColors: Boolean = true,
    content: @Composable () -> Unit,
) {
    val darkTheme =
        when (themePreference) {
            ThemePreference.SYSTEM -> isSystemInDarkTheme()
            ThemePreference.DARK -> true
            ThemePreference.LIGHT -> false
        }
    val context = LocalContext.current
    val wallpaperColors = dynamicColor && isDynamicColorSupported()
    val isMoonlessNight = darkTheme && moonlessNight
    val settledScheme =
        if (wallpaperColors) {
            remember(context, darkTheme, isMoonlessNight) {
                val wallpaper = if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
                if (isMoonlessNight) wallpaper.amoled() else wallpaper
            }
        } else {
            remember(colorPalette, darkTheme, contrastLevel, isMoonlessNight) {
                colorPalette.colorScheme(darkTheme, contrastLevel, isAmoled = isMoonlessNight)
            }
        }
    val colorScheme =
        if (animateColors) {
            animateColorScheme(settledScheme, animationSpec = { tween(COLOR_SCHEME_ANIMATION_MILLIS) })
        } else {
            settledScheme
        }
    SideEffect {
        val activity = context as? ComponentActivity ?: return@SideEffect
        activity.enableEdgeToEdge(
            statusBarStyle =
                if (darkTheme) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT,
                    )
                },
            navigationBarStyle =
                if (darkTheme) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT,
                    )
                },
        )
    }
    val extendedColors =
        remember(settledScheme.primary, darkTheme) {
            abstrakExtendedColors(primary = settledScheme.primary, isLight = !darkTheme)
        }
    val backgrounds = abstrakBackgrounds(colorScheme, darkTheme = darkTheme)
    val colorMode =
        AbstrakColorMode(
            isDark = darkTheme,
            contrastLevel = if (wallpaperColors) ContrastLevel.STANDARD else contrastLevel,
            moonlessNight = isMoonlessNight,
            settledScheme = settledScheme,
        )
    CompositionLocalProvider(
        LocalAbstrakExtendedColors provides extendedColors,
        LocalAbstrakBackgrounds provides backgrounds,
        LocalAbstrakColorMode provides colorMode,
    ) {
        MaterialExpressiveTheme(
            colorScheme = colorScheme,
            motionScheme = MotionScheme.expressive(),
            typography = AbstrakTypography,
            content = content,
        )
    }
}
