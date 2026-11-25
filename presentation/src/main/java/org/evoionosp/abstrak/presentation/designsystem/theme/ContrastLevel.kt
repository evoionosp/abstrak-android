package org.evoionosp.abstrak.presentation.designsystem.theme
import com.materialkolor.Contrast

/**
 * How strongly the app's colors contrast, Settings > Appearance > Color. Every palette is generated
 * at the chosen level: higher levels move text, icons and outlines further from their backgrounds.
 */
enum class ContrastLevel(
    /** MaterialKolor's contrast level, from -1 (reduced) through 0 (standard) to 1 (high). */
    internal val value: Double,
) {
    REDUCED(Contrast.Reduced.value),
    STANDARD(Contrast.Default.value),
    MEDIUM(Contrast.Medium.value),
    HIGH(Contrast.High.value),
    ;

    companion object {
        val DEFAULT = STANDARD

        /** Parses a stored level name, falling back to [DEFAULT]. */
        fun fromName(name: String): ContrastLevel = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}
