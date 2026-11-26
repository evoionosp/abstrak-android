package org.evoionosp.abstrak.presentation.player.theme
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color

/** How far the card's container and track tones move from the card toward the accent, so they sit on its tint. */
private const val CONTAINER_MIX = 0.16f
private const val TRACK_MIX = 0.28f

/** The player card: the app's surface tinted toward the cover's dominant color by [blend]. */
internal fun playerCardColor(
    surface: Color,
    dominant: Color,
    blend: Float,
): Color = surface.mixedWith(dominant, blend)

/**
 * This cover scheme on the player card: the card is its surface, and its container and track tones
 * are mixed from the card toward the accent so they sit on the tint. Everything else, accents,
 * text, outlines and the sheets' containers, comes from the cover scheme.
 */
internal fun ColorScheme.onPlayerCard(card: Color): ColorScheme =
    copy(
        surface = card,
        surfaceContainerHigh = card.mixedWith(primary, CONTAINER_MIX),
        surfaceVariant = card.mixedWith(primary, TRACK_MIX),
    )

internal fun Color.mixedWith(
    other: Color,
    ratio: Float,
): Color {
    val r = ratio.coerceIn(0f, 1f)
    return Color(
        red * (1 - r) + other.red * r,
        green * (1 - r) + other.green * r,
        blue * (1 - r) + other.blue * r,
        alpha * (1 - r) + other.alpha * r,
    )
}
