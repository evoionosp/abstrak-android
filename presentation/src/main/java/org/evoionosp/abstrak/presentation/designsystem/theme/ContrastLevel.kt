package org.evoionosp.abstrak.presentation.designsystem.theme
import com.materialkolor.Contrast

/** No reduced level: the 2025 color spec defines none, and Android's contrast setting offers these three too. */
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

        fun fromName(name: String): ContrastLevel = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}
