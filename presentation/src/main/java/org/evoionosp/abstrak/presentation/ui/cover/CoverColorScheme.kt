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

/** A cover's color scheme as it is worked out. */
internal sealed interface CoverScheme {
    /** The cover's colors are still being pulled. */
    data object Pending : CoverScheme

    /** Worked out: [scheme] from the cover's colors, or null when the cover gives none. */
    data class Ready(
        val scheme: ColorScheme?,
    ) : CoverScheme
}

/**
 * A whole color scheme from [cover]'s colors, at the app's light or dark mode, contrast and
 * Moonless Night, worked out off the main thread: [CoverScheme.Pending] until then.
 */
@Composable
internal fun rememberCoverScheme(cover: CoverArt): CoverScheme {
    val colorMode = MaterialTheme.colorMode
    val load = rememberArtColorsLoad(rememberAuthorizedImageRequest(cover))
    val coverScheme by produceState<CoverScheme>(
        initialValue = CoverScheme.Pending,
        load,
        colorMode.isDark,
        colorMode.contrastLevel,
        colorMode.moonlessNight,
    ) {
        if (!load.isDone) return@produceState
        value =
            CoverScheme.Ready(
                load.colors?.let {
                    withContext(Dispatchers.Default) {
                        coverColorScheme(
                            it,
                            colorMode.isDark,
                            colorMode.contrastLevel,
                            isAmoled = colorMode.moonlessNight,
                        )
                    }
                },
            )
    }
    return coverScheme
}

/**
 * [scheme] as the page's colors, falling back to the app's own while there is none, animating
 * whenever it changes after that (a new cover, light or dark, contrast).
 */
@Composable
internal fun animateCoverColorScheme(scheme: CoverScheme): ColorScheme =
    animateColorScheme(
        (scheme as? CoverScheme.Ready)?.scheme ?: MaterialTheme.colorMode.settledScheme,
        animationSpec = { tween(COLOR_SCHEME_ANIMATION_MILLIS) },
        label = "CoverColors",
    )
