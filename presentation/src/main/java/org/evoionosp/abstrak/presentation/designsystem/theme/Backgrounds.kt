package org.evoionosp.abstrak.presentation.designsystem.theme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

@Immutable
data class AbstrakBackgrounds(
    val screenTop: Color,
    val screenBottom: Color,
)

internal fun abstrakBackgrounds(
    scheme: ColorScheme,
    darkTheme: Boolean,
): AbstrakBackgrounds =
    if (darkTheme) {
        AbstrakBackgrounds(screenTop = scheme.surface, screenBottom = scheme.surface)
    } else {
        AbstrakBackgrounds(screenTop = scheme.surface, screenBottom = scheme.surfaceContainerLowest)
    }

/**
 * MaterialKolor's AMOLED dark colors (`isAmoled`) for a scheme it didn't generate: the wallpaper's,
 * which comes from Android. The background and surface go pure black and the text and icons on
 * them pure white; every other role, the containers included, keeps its color.
 */
internal fun ColorScheme.amoled(): ColorScheme =
    copy(
        background = Color.Black,
        surface = Color.Black,
        onBackground = Color.White,
        onSurface = Color.White,
    )

val LocalAbstrakBackgrounds =
    staticCompositionLocalOf { abstrakBackgrounds(lightColorScheme(), darkTheme = false) }

@Suppress("UnusedReceiverParameter")
val MaterialTheme.backgrounds: AbstrakBackgrounds
    @Composable
    @ReadOnlyComposable
    get() = LocalAbstrakBackgrounds.current

@Composable
fun screenBackgroundBrush(): Brush =
    with(MaterialTheme.backgrounds) { Brush.verticalGradient(colors = listOf(screenTop, screenBottom)) }
