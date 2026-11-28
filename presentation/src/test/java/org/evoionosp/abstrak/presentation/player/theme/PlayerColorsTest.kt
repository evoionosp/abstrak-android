package org.evoionosp.abstrak.presentation.player.theme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.materialkolor.hct.Hct
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import org.evoionosp.abstrak.presentation.designsystem.theme.ContrastLevel
import org.evoionosp.abstrak.presentation.ui.cover.ArtColors
import org.evoionosp.abstrak.presentation.ui.cover.MIN_SEED_CHROMA
import org.evoionosp.abstrak.presentation.ui.cover.artColorsOf
import org.evoionosp.abstrak.presentation.ui.cover.coverColorScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerColorsTest {
    private val yellow = Color(0xFFFFD600)

    @Test
    fun `mostly gray art with a yellow element seeds yellow, while gray covers most of it`() {
        val pixels = IntArray(48) { 0xFF808080.toInt() } + IntArray(16) { yellow.toArgb() }
        val art = requireNotNull(artColorsOf(pixels))
        assertClose(Color(0xFF808080), art.dominant)
        assertClose(yellow, requireNotNull(art.seed))
    }

    @Test
    fun `all gray art has no seed, only the gray covering most of it`() {
        val pixels = IntArray(40) { 0xFF202020.toInt() } + IntArray(24) { 0xFFE0E0E0.toInt() }
        val art = requireNotNull(artColorsOf(pixels))
        assertClose(Color(0xFF202020), art.dominant)
        assertNull(art.seed)
    }

    @Test
    fun `a barely tinted cover counts as gray`() {
        val tintedGray = Hct.from(60.0, MIN_SEED_CHROMA - 2.5, 50.0).toInt()
        assertNull(requireNotNull(artColorsOf(IntArray(64) { tintedGray })).seed)
    }

    @Test
    fun `art with no opaque pixel has no colors`() {
        assertNull(artColorsOf(IntArray(16) { 0x00FF0000 }))
        assertNull(artColorsOf(intArrayOf()))
    }

    @Test
    fun `a dark cover scheme pops a light accent near the seed hue, with readable pairs`() {
        val scheme = coverColorScheme(ArtColors(dominant = Color.DarkGray, seed = yellow), isDark = true, ContrastLevel.STANDARD)
        assertTrue(scheme.primary.luminance() > 0.4f)
        assertTrue(hueDistance(scheme.primary, yellow) < 25.0)
        assertTrue(contrastRatio(scheme.primary, scheme.onPrimary) >= 4.5)
        assertTrue(contrastRatio(scheme.onSurface, scheme.surface) >= 4.5)
    }

    @Test
    fun `a light cover scheme pops a dark accent, with readable pairs`() {
        val scheme = coverColorScheme(ArtColors(dominant = Color.LightGray, seed = yellow), isDark = false, ContrastLevel.STANDARD)
        assertTrue(scheme.primary.luminance() < 0.5f)
        assertTrue(contrastRatio(scheme.primary, scheme.onPrimary) >= 4.5)
        assertTrue(contrastRatio(scheme.onSurface, scheme.surface) >= 4.5)
    }

    @Test
    fun `text stays readable on the tinted card whatever the cover, at every contrast level`() {
        val covers = listOf(Color.White, Color.Black, Color(0xFFE53935), Color(0xFF1E88E5), Color(0xFFFFEB3B))
        for (isDark in listOf(true, false)) {
            for (level in listOf(ContrastLevel.STANDARD, ContrastLevel.HIGH)) {
                for (dominant in covers) {
                    val scheme = coverColorScheme(ArtColors(dominant = dominant, seed = Color(0xFFE53935)), isDark, level)
                    val card = playerCardColor(scheme.surface, dominant, 0.38f)
                    val minimum = if (level == ContrastLevel.HIGH) 7.0 else 4.5
                    val label = "dominant=$dominant dark=$isDark level=$level"
                    assertTrue("onSurface $label", contrastRatio(scheme.onSurface, card) >= minimum)
                    assertTrue("onSurfaceVariant $label", contrastRatio(scheme.onSurfaceVariant, card) >= 4.5)
                }
            }
        }
    }

    @Test
    fun `a colorful cover still tints the card`() {
        val surface = Color(0xFF141218)
        val card = playerCardColor(surface, Color(0xFFE53935), 0.38f)
        assertTrue(Hct.fromInt(card.toArgb()).chroma > 10.0)
        assertEquals(Hct.fromInt(surface.toArgb()).tone, Hct.fromInt(card.toArgb()).tone, 1.0)
    }

    @Test
    fun `gray art yields honest gray accents`() {
        val scheme = coverColorScheme(ArtColors(dominant = Color(0xFF808080), seed = null), isDark = true, ContrastLevel.STANDARD)
        listOf(scheme.primary, scheme.secondaryContainer, scheme.tertiary).forEach { color ->
            assertTrue("$color is not gray", abs(color.red - color.green) < 0.01f && abs(color.green - color.blue) < 0.01f)
        }
        assertTrue(contrastRatio(scheme.primary, scheme.onPrimary) >= 4.5)
    }

    @Test
    fun `the cover scheme follows the app's contrast`() {
        val art = ArtColors(dominant = Color.DarkGray, seed = yellow)
        val ratios =
            ContrastLevel.entries.map { level ->
                val scheme = coverColorScheme(art, isDark = true, level)
                contrastRatio(scheme.onSurfaceVariant, scheme.surface)
            }
        assertEquals(ratios.sorted(), ratios)
        assertTrue(ratios.last() > ratios.first() + 1.0)
    }

    @Test
    fun `under moonless night the cover scheme is MaterialKolor's AMOLED one`() {
        val art = ArtColors(dominant = Color.DarkGray, seed = yellow)
        val amoled = coverColorScheme(art, isDark = true, ContrastLevel.STANDARD, isAmoled = true)
        val regular = coverColorScheme(art, isDark = true, ContrastLevel.STANDARD)
        assertEquals(Color.Black, amoled.surface)
        assertEquals(Color.White, amoled.onSurface)
        assertEquals(regular.primary, amoled.primary)
        assertEquals(regular.surfaceContainerLow, amoled.surfaceContainerLow)
    }

    @Test
    fun `the card takes the cover's dominant hue at the app surface's own tone`() {
        val surface = Color(0xFF1B1B1B)
        val card = Hct.fromInt(playerCardColor(surface, yellow, 0.38f).toArgb())
        assertEquals(Hct.fromInt(surface.toArgb()).tone, card.tone, 1.0)
        assertEquals(Hct.fromInt(yellow.toArgb()).hue, card.hue, 15.0)
    }

    @Test
    fun `on the card, its container and track tones lean toward the accent and the rest stays the cover's`() {
        val cover = coverColorScheme(ArtColors(dominant = Color.DarkGray, seed = yellow), isDark = true, ContrastLevel.STANDARD)
        val card = Color(0xFF3A3420)
        val player = cover.onPlayerCard(card)
        assertEquals(card, player.surface)
        assertEquals(card.red * 0.84f + cover.primary.red * 0.16f, player.surfaceContainerHigh.red, 0.002f)
        assertEquals(card.red * 0.72f + cover.primary.red * 0.28f, player.surfaceVariant.red, 0.002f)
        assertEquals(cover.primary, player.primary)
        assertEquals(cover.secondaryContainer, player.secondaryContainer)
        assertEquals(cover.onSurface, player.onSurface)
        assertEquals(cover.surfaceContainerLow, player.surfaceContainerLow)
    }

    private fun assertClose(
        expected: Color,
        actual: Color,
    ) {
        val x = expected.toArgb()
        val y = actual.toArgb()
        val distance = listOf(16, 8, 0).maxOf { shift -> abs(((x shr shift) and 0xFF) - ((y shr shift) and 0xFF)) }
        assertTrue("expected $expected, got $actual", distance <= 2)
    }

    private fun hueDistance(
        a: Color,
        b: Color,
    ): Double {
        val d = abs(Hct.fromInt(a.toArgb()).hue - Hct.fromInt(b.toArgb()).hue) % 360.0
        return if (d > 180.0) 360.0 - d else d
    }

    private fun contrastRatio(
        a: Color,
        b: Color,
    ): Double {
        val l1 = a.luminance().toDouble() + 0.05
        val l2 = b.luminance().toDouble() + 0.05
        return max(l1, l2) / min(l1, l2)
    }
}
