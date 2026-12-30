package org.evoionosp.abstrak.presentation.ui.cover

import android.content.Context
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
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.evoionosp.abstrak.domain.settings.AppSettings
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakColorMode
import org.evoionosp.abstrak.presentation.designsystem.theme.COLOR_SCHEME_ANIMATION_MILLIS
import org.evoionosp.abstrak.presentation.designsystem.theme.ContrastLevel
import org.evoionosp.abstrak.presentation.designsystem.theme.colorMode
import org.evoionosp.abstrak.presentation.designsystem.theme.isDynamicColorSupported
import org.evoionosp.abstrak.presentation.ui.image.CoverArt
import org.evoionosp.abstrak.presentation.ui.image.rememberAuthorizedImageRequest

internal fun coverColorScheme(
    art: ArtColors,
    isDark: Boolean,
    contrastLevel: ContrastLevel,
    isAmoled: Boolean = false,
): ColorScheme {
    val key = CoverSchemeKey(art, isDark, contrastLevel, isAmoled)
    cachedCoverScheme(key)?.let { return it }
    val scheme =
        dynamicColorScheme(
            seedColor = art.seed ?: art.dominant,
            isDark = isDark,
            isAmoled = isAmoled,
            style = if (art.seed != null) PaletteStyle.Vibrant else PaletteStyle.Monochrome,
            contrastLevel = contrastLevel.value,
            specVersion = ColorSpec.SpecVersion.SPEC_2025,
        )
    synchronized(coverSchemes) { coverSchemes[key] = scheme }
    return scheme
}

/** The scheme [coverColorScheme] last generated for these, if it's still kept: a first frame can draw it at once. */
internal fun cachedCoverColorScheme(
    art: ArtColors,
    isDark: Boolean,
    contrastLevel: ContrastLevel,
    isAmoled: Boolean = false,
): ColorScheme? = cachedCoverScheme(CoverSchemeKey(art, isDark, contrastLevel, isAmoled))

private data class CoverSchemeKey(
    val art: ArtColors,
    val isDark: Boolean,
    val contrastLevel: ContrastLevel,
    val isAmoled: Boolean,
)

private const val MAX_KEPT_COVER_SCHEMES = 8

/** The latest generated schemes, least recently used first. */
private val coverSchemes =
    object : LinkedHashMap<CoverSchemeKey, ColorScheme>(MAX_KEPT_COVER_SCHEMES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<CoverSchemeKey, ColorScheme>?): Boolean =
            size > MAX_KEPT_COVER_SCHEMES
    }

private fun cachedCoverScheme(key: CoverSchemeKey): ColorScheme? = synchronized(coverSchemes) { coverSchemes[key] }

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
        // worked out ahead of a page's first frame, it draws on that frame
        initialValue = load.schemeInMemory(colorMode) ?: CoverScheme.Pending,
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

/** The scheme the cover's colors make, if memory has it; null while it takes work off the main thread. */
private fun ArtColorsLoad.schemeInMemory(colorMode: AbstrakColorMode): CoverScheme? {
    if (!isDone) return null
    val art = colors ?: return CoverScheme.Ready(scheme = null)
    return cachedCoverColorScheme(art, colorMode.isDark, colorMode.contrastLevel, isAmoled = colorMode.moonlessNight)
        ?.let { CoverScheme.Ready(it) }
}

@Composable
internal fun animateCoverColorScheme(scheme: CoverScheme): ColorScheme =
    animateColorScheme(
        (scheme as? CoverScheme.Ready)?.scheme ?: MaterialTheme.colorMode.settledScheme,
        animationSpec = { tween(COLOR_SCHEME_ANIMATION_MILLIS) },
        label = "CoverColors",
    )

/**
 * Pulls [cover]'s colors from the device alone and generates the schemes drawn from them, light and dark, at the
 * contrast and Moonless Night the app's colors take from [settings], so a first frame themed from the cover finds them.
 */
internal suspend fun prepareCoverColorsOnDevice(
    context: Context,
    cover: CoverArt,
    settings: AppSettings,
    dispatcher: CoroutineDispatcher,
) {
    val art = artColorsOnDevice(context, cover, dispatcher) ?: return
    // as AbstrakTheme's color mode has it: the wallpaper's colors come at the standard contrast
    val contrastLevel =
        if (settings.useDynamicColor && isDynamicColorSupported()) {
            ContrastLevel.STANDARD
        } else {
            ContrastLevel.fromName(settings.contrastLevel)
        }
    withContext(dispatcher) {
        coverColorScheme(art, isDark = false, contrastLevel)
        coverColorScheme(art, isDark = true, contrastLevel, isAmoled = settings.useMoonlessNight)
    }
}
