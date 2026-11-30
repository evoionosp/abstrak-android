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

internal sealed interface CoverScheme {
    data object Pending : CoverScheme

    /** Worked out: [scheme] from the cover's colors, or null when the cover gives none. */
    data class Ready(
        val scheme: ColorScheme?,
    ) : CoverScheme
}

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

@Composable
internal fun animateCoverColorScheme(scheme: CoverScheme): ColorScheme =
    animateColorScheme(
        (scheme as? CoverScheme.Ready)?.scheme ?: MaterialTheme.colorMode.settledScheme,
        animationSpec = { tween(COLOR_SCHEME_ANIMATION_MILLIS) },
        label = "CoverColors",
    )
