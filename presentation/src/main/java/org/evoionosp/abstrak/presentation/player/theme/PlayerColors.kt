package org.evoionosp.abstrak.presentation.player.theme
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.materialkolor.hct.Hct

/** How far the card's container and track tones move from the card toward the accent, so they sit on its tint. */
private const val CONTAINER_MIX = 0.16f
private const val TRACK_MIX = 0.28f

/** Keeps the surface's tone, so text stays readable on the card whatever the cover's colors. */
internal fun playerCardColor(
    surface: Color,
    dominant: Color,
    blend: Float,
): Color {
    val tone = Hct.fromInt(surface.toArgb()).tone
    val accent = Hct.fromInt(dominant.toArgb())
    return Color(Hct.from(accent.hue, accent.chroma * blend.coerceIn(0f, 1f), tone).toInt()).copy(alpha = surface.alpha)
}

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
