package org.evoionosp.abstrak.domain.diagnostics

/** The app build and the device it runs on, as a bug report gives them. */
data class AppEnvironment(
    /** With the flavor and build type: `0.1.1-foss-release`. */
    val versionName: String,
    val versionCode: Long,
    val androidRelease: String,
    val apiLevel: Int,
    val manufacturer: String,
    val model: String,
    /** The package that installed the app (a store, or the system's installer); null when unknown. */
    val installer: String?,
) {
    val appVersion: String
        get() = "$versionName ($versionCode)"

    val androidVersion: String
        get() = "Android $androidRelease (API $apiLevel)"

    /** Many models already start with the manufacturer's name. */
    val device: String
        get() = if (model.startsWith(manufacturer, ignoreCase = true)) model else "$manufacturer $model"
}
