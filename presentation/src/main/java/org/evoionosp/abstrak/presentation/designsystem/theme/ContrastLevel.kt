package org.evoionosp.abstrak.presentation.designsystem.theme
import com.materialkolor.Contrast

/**
 * How strongly the app's colors contrast, Settings > Appearance > Color. Every palette is generated
 * at the chosen level: higher levels move text, icons and outlines further from their backgrounds.
 * There is no reduced level: Material's 2025 color rules, which Hydrangea and the cover colors use,
 * define none (MaterialKolor's -1 barely differs from standard there), and Android's own
 * contrast setting offers these three too.
 */
enum class ContrastLevel(
    /** MaterialKolor's contrast level: 0 (standard) to 1 (high). */
    internal val value: Double,
) {
    STANDARD(Contrast.Default.value),
    MEDIUM(Contrast.Medium.value),
    HIGH(Contrast.High.value),
    ;

    companion object {
        val DEFAULT = STANDARD

        /** Parses a stored level name, falling back to [DEFAULT], which a stored REDUCED, from before it was dropped, also gets. */
        fun fromName(name: String): ContrastLevel = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}
