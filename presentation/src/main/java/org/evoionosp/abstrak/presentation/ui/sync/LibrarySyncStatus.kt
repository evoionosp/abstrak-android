package org.evoionosp.abstrak.presentation.ui.sync
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import org.evoionosp.abstrak.domain.library.model.SyncStatus
import org.evoionosp.abstrak.domain.library.sync.LibrarySyncPolicy
import org.evoionosp.abstrak.domain.library.sync.SyncFreshness
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.theme.extendedColors
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogAvailability

enum class LibrarySyncTone {
    OFFLINE,
    SYNCING,
    RECENT,
    AGING,
    OUTDATED,
}

sealed interface LibrarySyncLabel {
    data object Syncing : LibrarySyncLabel

    data object Never : LibrarySyncLabel

    data object JustNow : LibrarySyncLabel

    data class MinutesAgo(
        val minutes: Int,
    ) : LibrarySyncLabel

    data class HoursAgo(
        val hours: Int,
    ) : LibrarySyncLabel

    data class DaysAgo(
        val days: Int,
    ) : LibrarySyncLabel
}

data class LibrarySyncStatusModel(
    val tone: LibrarySyncTone,
    val label: LibrarySyncLabel,
)

/** What the cloud on Home and the Library tab speaks of: nothing while [Unknown], so it never flashes "Not synced yet". */
sealed interface SyncIndicator {
    /** The library's sync isn't read yet, or there's no library to speak of. */
    data object Unknown : SyncIndicator

    data class Known(
        val status: SyncStatus,
    ) : SyncIndicator
}

/** Null while the sync status or the network isn't read yet: the cloud isn't drawn. */
fun librarySyncStatusModel(
    indicator: SyncIndicator,
    availability: CatalogAvailability,
    nowMillis: Long,
): LibrarySyncStatusModel? =
    (indicator as? SyncIndicator.Known)
        ?.takeIf { availability.isKnown }
        ?.let { librarySyncStatusModel(it.status, availability.isOnline, nowMillis) }

/** Offline, the status is neutral whatever the last sync, since nothing can sync. */
fun librarySyncStatusModel(
    syncStatus: SyncStatus,
    isOnline: Boolean,
    nowMillis: Long,
): LibrarySyncStatusModel {
    val lastSyncedAtMillis = syncStatus.lastSyncedAtMillis
    if (!isOnline) return LibrarySyncStatusModel(LibrarySyncTone.OFFLINE, syncedAgoLabel(lastSyncedAtMillis, nowMillis))
    if (syncStatus is SyncStatus.Syncing) {
        return LibrarySyncStatusModel(
            LibrarySyncTone.SYNCING,
            LibrarySyncLabel.Syncing,
        )
    }
    val tone =
        when (LibrarySyncPolicy.freshness(lastSyncedAtMillis, nowMillis)) {
            SyncFreshness.RECENT -> LibrarySyncTone.RECENT
            SyncFreshness.AGING -> LibrarySyncTone.AGING
            SyncFreshness.OUTDATED -> LibrarySyncTone.OUTDATED
        }
    return LibrarySyncStatusModel(tone, syncedAgoLabel(lastSyncedAtMillis, nowMillis))
}

private const val MINUTE_MILLIS = 60_000L
private const val MINUTES_PER_HOUR = 60L
private const val MINUTES_PER_DAY = 24 * MINUTES_PER_HOUR

private fun syncedAgoLabel(
    lastSyncedAtMillis: Long?,
    nowMillis: Long,
): LibrarySyncLabel {
    if (lastSyncedAtMillis == null) return LibrarySyncLabel.Never
    val minutes = (nowMillis - lastSyncedAtMillis).coerceAtLeast(0) / MINUTE_MILLIS
    return when {
        minutes < 1 -> LibrarySyncLabel.JustNow
        minutes < MINUTES_PER_HOUR -> LibrarySyncLabel.MinutesAgo(minutes.toInt())
        minutes < MINUTES_PER_DAY -> LibrarySyncLabel.HoursAgo((minutes / MINUTES_PER_HOUR).toInt())
        else -> LibrarySyncLabel.DaysAgo((minutes / MINUTES_PER_DAY).toInt())
    }
}

@Composable
fun LibrarySyncStatusModel.text(): String {
    val status = label.text()
    return if (tone == LibrarySyncTone.OFFLINE) stringResource(R.string.library_sync_offline_label, status) else status
}

val LibrarySyncTone.icon: ImageVector
    get() =
        when (this) {
            LibrarySyncTone.OFFLINE -> Icons.Rounded.CloudOff
            LibrarySyncTone.SYNCING -> Icons.Rounded.CloudSync
            LibrarySyncTone.RECENT -> Icons.Rounded.CloudDone
            LibrarySyncTone.AGING -> Icons.Rounded.Cloud
            LibrarySyncTone.OUTDATED -> Icons.Rounded.CloudOff
        }

/** Container and content colors, for the status on a pill or in a circle. */
@Composable
fun LibrarySyncTone.containerColors(): Pair<Color, Color> =
    when (this) {
        LibrarySyncTone.OFFLINE -> {
            MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurfaceVariant
        }

        LibrarySyncTone.SYNCING -> {
            MaterialTheme.colorScheme.surfaceContainer to MaterialTheme.colorScheme.onSurfaceVariant
        }

        LibrarySyncTone.RECENT -> {
            MaterialTheme.extendedColors.successContainer to MaterialTheme.extendedColors.onSuccessContainer
        }

        LibrarySyncTone.AGING -> {
            MaterialTheme.extendedColors.warningContainer to MaterialTheme.extendedColors.onWarningContainer
        }

        LibrarySyncTone.OUTDATED -> {
            MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        }
    }

/** The status color for an icon on its own, with nothing behind it. */
@Composable
fun LibrarySyncTone.iconColor(): Color =
    when (this) {
        LibrarySyncTone.OFFLINE, LibrarySyncTone.SYNCING -> MaterialTheme.colorScheme.onSurfaceVariant
        LibrarySyncTone.RECENT -> MaterialTheme.extendedColors.success
        LibrarySyncTone.AGING -> MaterialTheme.extendedColors.warning
        LibrarySyncTone.OUTDATED -> MaterialTheme.colorScheme.error
    }

@Composable
fun LibrarySyncLabel.text(): String =
    when (this) {
        LibrarySyncLabel.Syncing -> stringResource(R.string.library_sync_syncing)
        LibrarySyncLabel.Never -> stringResource(R.string.library_sync_never)
        LibrarySyncLabel.JustNow -> stringResource(R.string.library_sync_just_now)
        is LibrarySyncLabel.MinutesAgo -> pluralStringResource(R.plurals.library_sync_minutes_ago, minutes, minutes)
        is LibrarySyncLabel.HoursAgo -> pluralStringResource(R.plurals.library_sync_hours_ago, hours, hours)
        is LibrarySyncLabel.DaysAgo -> pluralStringResource(R.plurals.library_sync_days_ago, days, days)
    }
