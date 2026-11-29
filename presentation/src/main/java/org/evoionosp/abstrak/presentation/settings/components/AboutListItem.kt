package org.evoionosp.abstrak.presentation.settings.components

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.list.AbstrakListItem
import org.evoionosp.abstrak.presentation.ui.clipboard.appConfirmsCopy
import org.evoionosp.abstrak.presentation.ui.clipboard.copyOnLongPress
import org.evoionosp.abstrak.presentation.ui.clipboard.rememberCopyToClipboard

/**
 * The app's name and its build's full version ("Abstrak 1.0.0-play-release") over its copyright. A
 * tap does nothing. A long press copies the first line, with haptic feedback, and with [confirmsCopy]
 * a snackbar says it was copied: below Android 13, as from 13 on the system confirms a copy itself.
 * TalkBack reads the row as one item, with copying as its long-press action.
 */
@Composable
internal fun AboutListItem(
    modifier: Modifier = Modifier,
    confirmsCopy: Boolean = appConfirmsCopy(Build.VERSION.SDK_INT),
) {
    val version = stringResource(R.string.preferences_about_version, rememberAppVersionName().orEmpty()).trim()
    val copyLabel = stringResource(R.string.preferences_about_copy_version)
    val copy = rememberCopyToClipboard(confirmsCopy)
    AbstrakListItem(
        headline = version,
        supporting = stringResource(R.string.preferences_about_copyright),
        modifier =
            modifier
                // a long press and nothing else: without a click, a tap shows no ripple and TalkBack offers none
                .copyOnLongPress(version, copy)
                .semantics(mergeDescendants = true) {
                    onLongClick(label = copyLabel) {
                        copy(version)
                        true
                    }
                },
    )
}

/** This build's full version name as the system has it ("1.0.0-play-release"), or null if it has none. */
@Composable
private fun rememberAppVersionName(): String? {
    val context = LocalContext.current
    return remember(context) { context.appVersionName() }
}

private fun Context.appVersionName(): String? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0)).versionName
    } else {
        @Suppress("DEPRECATION")
        packageManager.getPackageInfo(packageName, 0).versionName
    }
