package org.evoionosp.abstrak.presentation.designsystem.theme
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.materialkolor.MaterialKolors
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.ktx.DynamicScheme
import com.materialkolor.material3.toColorScheme
import java.util.concurrent.ConcurrentHashMap

/**
 * A new palette needs an entry here and its name in the settings picker, which lists the palettes in this
 * order: the default first and the rest round the color wheel.
 */
enum class ColorPalette(
    internal val seed: Color,
    internal val style: PaletteStyle,
    internal val specVersion: ColorSpec.SpecVersion,
) {
    /** The default: the theme exported from MaterialKolor Builder 2.0.0. */
    HYDRANGEA(Color(0xFF749FFF), PaletteStyle.Expressive, ColorSpec.SpecVersion.SPEC_2025),
    ORCHID(Color(0xFFDA89F2), PaletteStyle.Expressive, ColorSpec.SpecVersion.SPEC_2025),
    RASPBERRY(Color(0xFFBE3971), PaletteStyle.Expressive, ColorSpec.SpecVersion.SPEC_2025),
    POPPY(Color(0xFFDC6B4F), PaletteStyle.Expressive, ColorSpec.SpecVersion.SPEC_2025),

    /** The app's original green theme: Tonal Spot on the 2021 spec regenerates its colors within 1/255. */
    FERN(Color(0xFF388648), PaletteStyle.TonalSpot, ColorSpec.SpecVersion.SPEC_2021),
    JADE(Color(0xFF008975), PaletteStyle.Expressive, ColorSpec.SpecVersion.SPEC_2025),
    SPRUCE(Color(0xFF007887), PaletteStyle.Expressive, ColorSpec.SpecVersion.SPEC_2025),
    ;

    /** [isAmoled] is Moonless Night. Schemes take milliseconds to generate, so each is cached for the process. */
    fun colorScheme(
        isDark: Boolean,
        contrastLevel: ContrastLevel,
        isAmoled: Boolean = false,
    ): ColorScheme {
        val amoled = isAmoled && isDark
        return generatedSchemes.getOrPut(SchemeKey(this, isDark, contrastLevel, amoled)) {
            dynamicScheme(isDark, contrastLevel).toColorScheme(isAmoled = amoled)
        }
    }

    /** Generates this palette's light and dark schemes ahead of their first use, off the main thread. */
    fun prepare(
        contrastLevel: ContrastLevel,
        isAmoled: Boolean = false,
    ) {
        colorScheme(isDark = false, contrastLevel = contrastLevel)
        colorScheme(isDark = true, contrastLevel = contrastLevel, isAmoled = isAmoled)
    }

    /** The colors a palette picker shows for this palette. It computes only those, not the whole scheme. */
    fun swatch(
        isDark: Boolean,
        contrastLevel: ContrastLevel,
    ): PaletteSwatch {
        val colors = MaterialKolors(dynamicScheme(isDark, contrastLevel))
        return PaletteSwatch(
            primary = colors.primary(),
            secondaryContainer = colors.secondaryContainer(),
            tertiaryContainer = colors.tertiaryContainer(),
        )
    }

    private fun dynamicScheme(
        isDark: Boolean,
        contrastLevel: ContrastLevel,
    ) = DynamicScheme(
        seedColor = seed,
        isDark = isDark,
        style = style,
        contrastLevel = contrastLevel.value,
        specVersion = specVersion,
    )

    companion object {
        val DEFAULT = HYDRANGEA

        fun fromName(name: String): ColorPalette = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

@Immutable
data class PaletteSwatch(
    val primary: Color,
    val secondaryContainer: Color,
    val tertiaryContainer: Color,
)

private data class SchemeKey(
    val palette: ColorPalette,
    val isDark: Boolean,
    val contrastLevel: ContrastLevel,
    val isAmoled: Boolean,
)

private val generatedSchemes = ConcurrentHashMap<SchemeKey, ColorScheme>()
