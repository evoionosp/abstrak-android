package org.evoionosp.abstrak.data.diagnostics
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import org.evoionosp.abstrak.domain.diagnostics.AppEnvironment

/** The app build, from the package manager, and the device it runs on. */
fun Context.readAppEnvironment(): AppEnvironment {
    val info = packageInfo()
    return AppEnvironment(
        versionName = info?.versionName.orEmpty(),
        versionCode = info?.let(PackageInfoCompat::getLongVersionCode) ?: 0L,
        androidRelease = Build.VERSION.RELEASE.orEmpty(),
        apiLevel = Build.VERSION.SDK_INT,
        manufacturer = Build.MANUFACTURER.orEmpty(),
        model = Build.MODEL.orEmpty(),
        installer = installerPackage(),
    )
}

private fun Context.packageInfo(): PackageInfo? =
    try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0)
        }
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

private fun Context.installerPackage(): String? =
    try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            packageManager.getInstallSourceInfo(packageName).installingPackageName
        } else {
            @Suppress("DEPRECATION")
            packageManager.getInstallerPackageName(packageName)
        }
    } catch (_: Exception) {
        // not knowing who installed the app leaves the line out, nothing more
        null
    }
