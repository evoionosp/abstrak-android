package org.evoionosp.abstrak.presentation.designsystem.theme
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.materialkolor.Contrast
import com.materialkolor.PaletteStyle
import com.materialkolor.material3.dynamicColorScheme
import kotlin.math.abs
import kotlin.math.cbrt
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt
import org.evoionosp.abstrak.domain.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorPaletteTest {
    @Test
    fun `the default palette is hydrangea at standard contrast, as the stored defaults name them`() {
        assertEquals(ColorPalette.HYDRANGEA, ColorPalette.DEFAULT)
        assertEquals(ContrastLevel.STANDARD, ContrastLevel.DEFAULT)
        assertEquals(ColorPalette.DEFAULT, ColorPalette.fromName(AppSettings.DEFAULT_COLOR_PALETTE))
        assertEquals(ContrastLevel.DEFAULT, ContrastLevel.fromName(AppSettings.DEFAULT_CONTRAST_LEVEL))
    }

    @Test
    fun `stored names map back, and names this version doesn't know fall back to the defaults`() {
        ColorPalette.entries.forEach { assertEquals(it, ColorPalette.fromName(it.name)) }
        ContrastLevel.entries.forEach { assertEquals(it, ContrastLevel.fromName(it.name)) }
        assertEquals(ColorPalette.DEFAULT, ColorPalette.fromName("SUNSET"))
        assertEquals(ContrastLevel.DEFAULT, ContrastLevel.fromName("MAXIMUM"))
    }

    @Test
    fun `a stored reduced level, dropped because the 2025 rules have none, reads as standard`() {
        assertEquals(ContrastLevel.STANDARD, ContrastLevel.fromName("REDUCED"))
    }

    @Test
    fun `contrast levels are MaterialKolor's default, medium and high`() {
        assertEquals(Contrast.Default.value, ContrastLevel.STANDARD.value, 0.0)
        assertEquals(Contrast.Medium.value, ContrastLevel.MEDIUM.value, 0.0)
        assertEquals(Contrast.High.value, ContrastLevel.HIGH.value, 0.0)
    }

    @Test
    fun `every Expressive palette generates what a MaterialKolor export of its seed generates, at every contrast`() {
        val expressive = ColorPalette.entries.filter { it.style == PaletteStyle.Expressive }
        assertEquals(
            listOf(0xFF749FFF, 0xFFDA89F2, 0xFFBE3971, 0xFFDC6B4F, 0xFF008975, 0xFF007887).map(::Color),
            expressive.map { it.seed },
        )
        expressive.forEach { palette ->
            listOf(false, true).forEach { isDark ->
                ContrastLevel.entries.forEach { level ->
                    val exported =
                        dynamicColorScheme(
                            seedColor = palette.seed,
                            isDark = isDark,
                            style = PaletteStyle.Expressive,
                            contrastLevel = level.value,
                        )
                    assertEquals("$palette dark=$isDark $level", exported.roles(), palette.colorScheme(isDark, level).roles())
                }
            }
        }
    }

    @Test
    fun `no two palettes come out too close to tell apart`() {
        val palettes = ColorPalette.entries
        for (i in palettes.indices) {
            for (j in i + 1 until palettes.size) {
                listOf(false, true).forEach { isDark ->
                    val a = palettes[i].swatch(isDark, ContrastLevel.STANDARD)
                    val b = palettes[j].swatch(isDark, ContrastLevel.STANDARD)
                    val distance =
                        listOf(
                            deltaE(a.primary, b.primary),
                            deltaE(a.secondaryContainer, b.secondaryContainer),
                            deltaE(a.tertiaryContainer, b.tertiaryContainer),
                        ).average()
                    assertTrue("${palettes[i]} and ${palettes[j]} (dark=$isDark) differ by only $distance", distance >= MIN_SWATCH_DISTANCE)
                }
            }
        }
    }

    @Test
    fun `hydrangea keeps its colors when the library changes`() {
        val light = ColorPalette.HYDRANGEA.colorScheme(isDark = false, ContrastLevel.STANDARD)
        assertEquals(Color(0xFF375CA9), light.primary)
        assertEquals(Color(0xFFA7C0FF), light.primaryContainer)
        assertEquals(Color(0xFF3E6758), light.secondary)
        assertEquals(Color(0xFFCDFBE7), light.secondaryContainer)
        assertEquals(Color(0xFF006D4D), light.tertiary)
        assertEquals(Color(0xFF8DFECD), light.tertiaryContainer)
        assertEquals(Color(0xFFFAF8FF), light.surface)
        val dark = ColorPalette.HYDRANGEA.colorScheme(isDark = true, ContrastLevel.STANDARD)
        assertEquals(Color(0xFFACC3FE), dark.primary)
        assertEquals(Color(0xFF2E4578), dark.primaryContainer)
    }

    @Test
    fun `fern reproduces the app's original green theme within one step per channel`() {
        val light = ColorPalette.FERN.colorScheme(isDark = false, ContrastLevel.STANDARD).roles()
        val dark = ColorPalette.FERN.colorScheme(isDark = true, ContrastLevel.STANDARD).roles()
        ORIGINAL_GREEN.forEach { (role, colors) ->
            val (originalLight, originalDark) = colors
            assertTrue("light $role ${light.getValue(role).hex()}", channelDistance(light.getValue(role), Color(originalLight)) <= 1)
            assertTrue("dark $role ${dark.getValue(role).hex()}", channelDistance(dark.getValue(role), Color(originalDark)) <= 1)
        }
    }

    @Test
    fun `a swatch shows its scheme's primary and its secondary and tertiary containers`() {
        ColorPalette.entries.forEach { palette ->
            listOf(false, true).forEach { isDark ->
                ContrastLevel.entries.forEach { level ->
                    val scheme = palette.colorScheme(isDark, level)
                    assertEquals(
                        "$palette dark=$isDark $level",
                        PaletteSwatch(scheme.primary, scheme.secondaryContainer, scheme.tertiaryContainer),
                        palette.swatch(isDark, level),
                    )
                }
            }
        }
    }

    @Test
    fun `each step up in contrast moves text further from its background`() {
        ColorPalette.entries.forEach { palette ->
            listOf(false, true).forEach { isDark ->
                val ratios =
                    ContrastLevel.entries.map { level ->
                        val scheme = palette.colorScheme(isDark, level)
                        contrastRatio(scheme.onSurfaceVariant, scheme.surface)
                    }
                assertEquals("$palette dark=$isDark $ratios", ratios.sorted(), ratios)
                assertNotEquals(ratios.first(), ratios.last(), 0.01)
            }
        }
    }

    @Test
    fun `amoled dark schemes are black and white where the content sits, and light schemes ignore it`() {
        ColorPalette.entries.forEach { palette ->
            val regular = palette.colorScheme(isDark = true, ContrastLevel.STANDARD)
            val amoled = palette.colorScheme(isDark = true, ContrastLevel.STANDARD, isAmoled = true)
            assertEquals(Color.Black, amoled.background)
            assertEquals(Color.Black, amoled.surface)
            assertEquals(Color.White, amoled.onBackground)
            assertEquals(Color.White, amoled.onSurface)
            assertEquals(regular.surfaceContainer, amoled.surfaceContainer)
            assertEquals(regular.primary, amoled.primary)
            assertSame(
                palette.colorScheme(isDark = false, ContrastLevel.STANDARD),
                palette.colorScheme(isDark = false, ContrastLevel.STANDARD, isAmoled = true),
            )
        }
    }

    @Test
    fun `each combination is generated once and kept`() {
        val first = ColorPalette.FERN.colorScheme(isDark = true, ContrastLevel.HIGH)
        assertSame(first, ColorPalette.FERN.colorScheme(isDark = true, ContrastLevel.HIGH))
    }

    private fun ColorScheme.roles(): Map<String, Color> =
        mapOf(
            "primary" to primary,
            "onPrimary" to onPrimary,
            "primaryContainer" to primaryContainer,
            "onPrimaryContainer" to onPrimaryContainer,
            "inversePrimary" to inversePrimary,
            "secondary" to secondary,
            "onSecondary" to onSecondary,
            "secondaryContainer" to secondaryContainer,
            "onSecondaryContainer" to onSecondaryContainer,
            "tertiary" to tertiary,
            "onTertiary" to onTertiary,
            "tertiaryContainer" to tertiaryContainer,
            "onTertiaryContainer" to onTertiaryContainer,
            "background" to background,
            "onBackground" to onBackground,
            "surface" to surface,
            "onSurface" to onSurface,
            "surfaceVariant" to surfaceVariant,
            "onSurfaceVariant" to onSurfaceVariant,
            "inverseSurface" to inverseSurface,
            "inverseOnSurface" to inverseOnSurface,
            "error" to error,
            "onError" to onError,
            "errorContainer" to errorContainer,
            "onErrorContainer" to onErrorContainer,
            "outline" to outline,
            "outlineVariant" to outlineVariant,
            "scrim" to scrim,
            "surfaceBright" to surfaceBright,
            "surfaceDim" to surfaceDim,
            "surfaceContainer" to surfaceContainer,
            "surfaceContainerHigh" to surfaceContainerHigh,
            "surfaceContainerHighest" to surfaceContainerHighest,
            "surfaceContainerLow" to surfaceContainerLow,
            "surfaceContainerLowest" to surfaceContainerLowest,
            "primaryFixed" to primaryFixed,
            "primaryFixedDim" to primaryFixedDim,
            "onPrimaryFixed" to onPrimaryFixed,
            "onPrimaryFixedVariant" to onPrimaryFixedVariant,
            "secondaryFixed" to secondaryFixed,
            "secondaryFixedDim" to secondaryFixedDim,
            "onSecondaryFixed" to onSecondaryFixed,
            "onSecondaryFixedVariant" to onSecondaryFixedVariant,
            "tertiaryFixed" to tertiaryFixed,
            "tertiaryFixedDim" to tertiaryFixedDim,
            "onTertiaryFixed" to onTertiaryFixed,
            "onTertiaryFixedVariant" to onTertiaryFixedVariant,
        )

    private fun channelDistance(
        a: Color,
        b: Color,
    ): Int {
        val x = a.toArgb()
        val y = b.toArgb()
        return listOf(16, 8, 0).maxOf { shift -> abs(((x shr shift) and 0xFF) - ((y shr shift) and 0xFF)) }
    }

    private fun contrastRatio(
        a: Color,
        b: Color,
    ): Double {
        val l1 = a.luminance().toDouble() + 0.05
        val l2 = b.luminance().toDouble() + 0.05
        return max(l1, l2) / min(l1, l2)
    }

    private fun Color.hex(): String = "#%06X".format(toArgb() and 0xFFFFFF)

    /** The CIE76 color difference: about 2 is just noticeable, and 10 apart reads as another color. */
    private fun deltaE(
        a: Color,
        b: Color,
    ): Double {
        val p = a.toLab()
        val q = b.toLab()
        return sqrt((p[0] - q[0]).pow(2) + (p[1] - q[1]).pow(2) + (p[2] - q[2]).pow(2))
    }

    private fun Color.toLab(): DoubleArray {
        fun linear(channel: Float): Double = channel.toDouble().let { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }

        fun f(t: Double): Double = if (t > 0.008856) cbrt(t) else 7.787 * t + 16.0 / 116
        val r = linear(red)
        val g = linear(green)
        val b = linear(blue)
        val x = f((0.4124 * r + 0.3576 * g + 0.1805 * b) / 0.95047)
        val y = f(0.2126 * r + 0.7152 * g + 0.0722 * b)
        val z = f((0.0193 * r + 0.1192 * g + 0.9505 * b) / 1.08883)
        return doubleArrayOf(116 * y - 16, 500 * (x - y), 200 * (y - z))
    }

    private companion object {
        /**
         * How far apart two palettes' swatches must be, as the average color difference of their three
         * colors. Seed #5B94E1 came out 6 from Hydrangea (4.8 in dark) and was left out; the closest
         * pair kept, Hydrangea and Orchid, is 15.7 (13.6 in dark).
         */
        const val MIN_SWATCH_DISTANCE = 10.0

        /** The original green theme as Material Theme Builder exported it: role to (light, dark). */
        val ORIGINAL_GREEN: Map<String, Pair<Long, Long>> =
            mapOf(
                "primary" to (0xFF36693E to 0xFF9CD49F),
                "onPrimary" to (0xFFFFFFFF to 0xFF013913),
                "primaryContainer" to (0xFFB8F1B9 to 0xFF1D5128),
                "onPrimaryContainer" to (0xFF1D5128 to 0xFFB8F1B9),
                "inversePrimary" to (0xFF9CD49F to 0xFF36693E),
                "secondary" to (0xFF516351 to 0xFFB8CCB5),
                "onSecondary" to (0xFFFFFFFF to 0xFF243425),
                "secondaryContainer" to (0xFFD4E8D1 to 0xFF3A4B3A),
                "onSecondaryContainer" to (0xFF3A4B3A to 0xFFD4E8D1),
                "tertiary" to (0xFF39656C to 0xFFA1CED6),
                "onTertiary" to (0xFFFFFFFF to 0xFF00363D),
                "tertiaryContainer" to (0xFFBDEAF3 to 0xFF1F4D54),
                "onTertiaryContainer" to (0xFF1F4D54 to 0xFFBDEAF3),
                "background" to (0xFFF7FBF2 to 0xFF101510),
                "onBackground" to (0xFF181D18 to 0xFFE0E4DB),
                "surface" to (0xFFF7FBF2 to 0xFF101510),
                "onSurface" to (0xFF181D18 to 0xFFE0E4DB),
                "surfaceVariant" to (0xFFDDE5D9 to 0xFF424940),
                "onSurfaceVariant" to (0xFF424940 to 0xFFC1C9BE),
                "inverseSurface" to (0xFF2D322C to 0xFFE0E4DB),
                "inverseOnSurface" to (0xFFEEF2E9 to 0xFF2D322C),
                "error" to (0xFFBA1A1A to 0xFFFFB4AB),
                "onError" to (0xFFFFFFFF to 0xFF690005),
                "errorContainer" to (0xFFFFDAD6 to 0xFF93000A),
                "onErrorContainer" to (0xFF93000A to 0xFFFFDAD6),
                "outline" to (0xFF727970 to 0xFF8B9389),
                "outlineVariant" to (0xFFC1C9BE to 0xFF424940),
                "scrim" to (0xFF000000 to 0xFF000000),
                "surfaceBright" to (0xFFF7FBF2 to 0xFF363A35),
                "surfaceDim" to (0xFFD7DBD3 to 0xFF101510),
                "surfaceContainer" to (0xFFEBEFE7 to 0xFF1C211C),
                "surfaceContainerHigh" to (0xFFE5E9E1 to 0xFF272B26),
                "surfaceContainerHighest" to (0xFFE0E4DB to 0xFF313630),
                "surfaceContainerLow" to (0xFFF1F5EC to 0xFF181D18),
                "surfaceContainerLowest" to (0xFFFFFFFF to 0xFF0B0F0B),
                "primaryFixed" to (0xFFB8F1B9 to 0xFFB8F1B9),
                "primaryFixedDim" to (0xFF9CD49F to 0xFF9CD49F),
                "onPrimaryFixed" to (0xFF002108 to 0xFF002108),
                "onPrimaryFixedVariant" to (0xFF1D5128 to 0xFF1D5128),
                "secondaryFixed" to (0xFFD4E8D1 to 0xFFD4E8D1),
                "secondaryFixedDim" to (0xFFB8CCB5 to 0xFFB8CCB5),
                "onSecondaryFixed" to (0xFF0F1F11 to 0xFF0F1F11),
                "onSecondaryFixedVariant" to (0xFF3A4B3A to 0xFF3A4B3A),
                "tertiaryFixed" to (0xFFBDEAF3 to 0xFFBDEAF3),
                "tertiaryFixedDim" to (0xFFA1CED6 to 0xFFA1CED6),
                "onTertiaryFixed" to (0xFF001F24 to 0xFF001F24),
                "onTertiaryFixedVariant" to (0xFF1F4D54 to 0xFF1F4D54),
            )
    }
}
