package org.evoionosp.abstrak.presentation.designsystem.theme

enum class ThemePreference {
    SYSTEM,
    DARK,
    LIGHT,
    ;

    companion object {
        fun fromName(name: String): ThemePreference = entries.firstOrNull { it.name == name } ?: SYSTEM
    }
}
