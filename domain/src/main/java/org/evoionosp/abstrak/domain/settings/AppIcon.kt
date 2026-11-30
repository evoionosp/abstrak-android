package org.evoionosp.abstrak.domain.settings

enum class AppIconPalette {
    FOREST,
    ISLAND,
}

/** Whether the app icon sits on a light or a dark background. */
enum class AppIconVariant {
    LIGHT,
    DARK,
}

/** The launcher icon picked in Settings > Appearance: a palette in its light or dark variant. */
enum class AppIcon(
    val palette: AppIconPalette,
    val variant: AppIconVariant,
) {
    ISLAND_LIGHT(AppIconPalette.ISLAND, AppIconVariant.LIGHT),
    ISLAND_DARK(AppIconPalette.ISLAND, AppIconVariant.DARK),
    FOREST_LIGHT(AppIconPalette.FOREST, AppIconVariant.LIGHT),
    FOREST_DARK(AppIconPalette.FOREST, AppIconVariant.DARK),
    ;

    fun withPalette(palette: AppIconPalette): AppIcon = of(palette, variant)

    fun withVariant(variant: AppIconVariant): AppIcon = of(palette, variant)

    companion object {
        val DEFAULT = ISLAND_LIGHT

        fun of(
            palette: AppIconPalette,
            variant: AppIconVariant,
        ): AppIcon = entries.first { it.palette == palette && it.variant == variant }

        fun fromName(name: String?): AppIcon = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}
