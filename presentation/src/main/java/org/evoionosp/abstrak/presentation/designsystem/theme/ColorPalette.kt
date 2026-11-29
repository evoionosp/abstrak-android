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
 * A color palette for the app, Settings > Appearance > Color: a seed color and the MaterialKolor
 * style that turns it into a whole Material color scheme, light or dark, at any [ContrastLevel].
 * A new palette needs only an entry here and its name in the settings picker. The picker lists
 * them in this order, the default first and the rest round the color wheel. A test fails on two
 * palettes whose colors come out too close to tell apart.
 */
enum class ColorPalette(
    internal val seed: Color,
    internal val style: PaletteStyle,
    internal val specVersion: ColorSpec.SpecVersion,
) {
    /**
     * The default: the theme exported from MaterialKolor Builder 2.0.0, seed #749FFF in the
     * Expressive style on the 2025 spec, as its `DynamicMaterialExpressiveTheme` generates it.
     */
    HYDRANGEA(Color(0xFF749FFF), PaletteStyle.Expressive, ColorSpec.SpecVersion.SPEC_2025),

    /** Seed #DA89F2: an orchid purple, over green containers. */
    ORCHID(Color(0xFFDA89F2), PaletteStyle.Expressive, ColorSpec.SpecVersion.SPEC_2025),

    /** Seed #BE3971: a raspberry pink, over aqua containers. */
    RASPBERRY(Color(0xFFBE3971), PaletteStyle.Expressive, ColorSpec.SpecVersion.SPEC_2025),

    /** Seed #DC6B4F: a coral red, over sky blue containers. */
    POPPY(Color(0xFFDC6B4F), PaletteStyle.Expressive, ColorSpec.SpecVersion.SPEC_2025),

    /**
     * The app's original green theme, which Material Theme Builder exported as fixed colors: seed
     * #388648 in the Tonal Spot style on the 2021 spec generates them again, within 1/255.
     */
    FERN(Color(0xFF388648), PaletteStyle.TonalSpot, ColorSpec.SpecVersion.SPEC_2021),

    /** Seed #008975: a jade green, over amber containers. */
    JADE(Color(0xFF008975), PaletteStyle.Expressive, ColorSpec.SpecVersion.SPEC_2025),

    /** Seed #007887: a spruce blue-green, over lavender containers. */
    SPRUCE(Color(0xFF007887), PaletteStyle.Expressive, ColorSpec.SpecVersion.SPEC_2025),
    ;

    /**
     * This palette's color scheme. [isAmoled] is MaterialKolor's AMOLED mode, which the app calls
     * Moonless Night: in a dark scheme the background and surface are pure black and the text and
     * icons on them pure white. A light scheme ignores it. Generating a scheme takes a few
     * milliseconds, so each combination is generated once and kept for the life of the process.
     */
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

        /** Parses a stored palette name, falling back to [DEFAULT] for none this version knows. */
        fun fromName(name: String): ColorPalette = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/** A palette at a glance: its primary color over its secondary and tertiary containers. */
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
