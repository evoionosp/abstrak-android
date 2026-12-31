package org.evoionosp.abstrak.presentation.ui.stats

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.luminance
import kotlin.math.hypot

/** A card of listening: its days in the theme's primary, and the one to notice in the theme's accent. */
@Immutable
internal data class StatsColors(
    val card: Color,
    val onCard: Color,
    val listening: Color,
    val accent: Accent,
)

@Immutable
internal data class Accent(
    val color: Color,
    val onColor: Color,
)

internal object StatsDefaults {
    @Composable
    fun colors(): StatsColors {
        val scheme = MaterialTheme.colorScheme
        return remember(scheme) { colors(scheme) }
    }

    /** On the primary container, or on a plain card where primary wouldn't stand out on that, as in high contrast. */
    fun colors(scheme: ColorScheme): StatsColors {
        val isTinted = contrast(scheme.primary, scheme.primaryContainer) >= MIN_CONTRAST
        val card = if (isTinted) scheme.primaryContainer else scheme.surfaceContainerHigh
        return StatsColors(
            card = card,
            onCard = if (isTinted) scheme.onPrimaryContainer else scheme.onSurface,
            listening = scheme.primary,
            accent = accent(scheme, listOf(card, scheme.primary)),
        )
    }

    /**
     * The tertiary container, mint in the default palette. Where that looks like one of [others], which it's drawn
     * among (Fern, many wallpapers), the inverse surface, if that's farther from them.
     */
    fun accent(
        scheme: ColorScheme,
        others: List<Color>,
    ): Accent {
        fun apart(accent: Accent) = others.minOf { distance(it, accent.color) }
        val container = Accent(scheme.tertiaryContainer, scheme.onTertiaryContainer)
        if (apart(container) >= MIN_DISTANCE) return container
        return listOf(container, Accent(scheme.inverseSurface, scheme.inverseOnSurface)).maxBy(::apart)
    }

    /** How different two colors look, hue included. */
    fun distance(
        one: Color,
        other: Color,
    ): Float {
        val a = one.convert(ColorSpaces.Oklab)
        val b = other.convert(ColorSpaces.Oklab)
        return hypot(hypot(a.red - b.red, a.green - b.green), a.blue - b.blue)
    }

    private fun contrast(
        one: Color,
        other: Color,
    ): Float {
        val (darker, lighter) = listOf(one.luminance(), other.luminance()).sorted()
        return (lighter + 0.05f) / (darker + 0.05f)
    }

    private const val MIN_DISTANCE = 0.11f

    /** What graphics need to be told from what they're drawn on (WCAG 1.4.11). */
    private const val MIN_CONTRAST = 3f
}
