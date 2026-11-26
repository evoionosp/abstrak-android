package org.evoionosp.abstrak.presentation.ui.cover

import androidx.compose.animation.core.tween
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.material3.dynamicColorScheme
import com.materialkolor.material3.ktx.animateColorScheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.evoionosp.abstrak.presentation.designsystem.theme.COLOR_SCHEME_ANIMATION_MILLIS
import org.evoionosp.abstrak.presentation.designsystem.theme.ContrastLevel
import org.evoionosp.abstrak.presentation.designsystem.theme.colorMode
import org.evoionosp.abstrak.presentation.ui.image.CoverArt
import org.evoionosp.abstrak.presentation.ui.image.rememberAuthorizedImageRequest

/**
 * The colors for a cover (Now Playing, Book Details): a whole scheme MaterialKolor generates from the cover's seed in
 * the Vibrant style, or in Monochrome when the cover has no color to seed from, matching the app's
 * light or dark mode, contrast and AMOLED mode (Moonless Night).
 */
internal fun coverColorScheme(
    art: ArtColors,
    isDark: Boolean,
    contrastLevel: ContrastLevel,
    isAmoled: Boolean = false,
): ColorScheme =
    dynamicColorScheme(
        seedColor = art.seed ?: art.dominant,
        isDark = isDark,
        isAmoled = isAmoled,
        style = if (art.seed != null) PaletteStyle.Vibrant else PaletteStyle.Monochrome,
        contrastLevel = contrastLevel.value,
        specVersion = ColorSpec.SpecVersion.SPEC_2025,
    )

/**
 * A whole color scheme from [cover]'s colors, at the app's light or dark mode, contrast and
 * Moonless Night, animating in from the app's own scheme once the cover's colors are pulled.
 */
@Composable
internal fun rememberCoverColorScheme(cover: CoverArt): ColorScheme {
    val colorMode = MaterialTheme.colorMode
    val appScheme = colorMode.settledScheme
    val art = rememberArtColors(rememberAuthorizedImageRequest(cover))
    val coverScheme by produceState<ColorScheme?>(
        initialValue = null,
        art,
        colorMode.isDark,
        colorMode.contrastLevel,
        colorMode.moonlessNight,
    ) {
        value =
            art?.let {
                withContext(Dispatchers.Default) {
                    coverColorScheme(it, colorMode.isDark, colorMode.contrastLevel, isAmoled = colorMode.moonlessNight)
                }
            }
    }
    return animateColorScheme(
        coverScheme ?: appScheme,
        animationSpec = { tween(COLOR_SCHEME_ANIMATION_MILLIS) },
        label = "CoverColors",
    )
}
