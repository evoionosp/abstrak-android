package org.evoionosp.abstrak.data.library.local.mapper
import org.evoionosp.abstrak.data.library.local.entity.LibrarySyncStateEntity
import org.evoionosp.abstrak.data.library.local.entity.LibrarySyncStateEntity.Status
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.SyncStatus

internal fun LibrarySyncStateEntity?.toDomain(): SyncStatus {
    if (this == null) {
        return SyncStatus.Idle
    }
    val error =
        error?.let {
            runCatching { CatalogError.valueOf(it) }.getOrDefault(CatalogError.UNKNOWN)
        }
    return when (Status.entries.firstOrNull { it.name == status }) {
        Status.SYNCING -> {
            SyncStatus.Syncing(lastSyncedAtMillis = lastSyncedAtMillis)
        }

        Status.SUCCESS -> {
            SyncStatus.Success(lastSyncedAtMillis = lastSyncedAtMillis)
        }

        Status.STALE -> {
            SyncStatus.Stale(
                lastSyncedAtMillis = lastSyncedAtMillis,
                reason = error ?: CatalogError.UNKNOWN,
            )
        }

        Status.FAILED -> {
            SyncStatus.Failed(
                reason = error ?: CatalogError.UNKNOWN,
                lastSyncedAtMillis = lastSyncedAtMillis,
            )
        }

        null -> {
            SyncStatus.Idle
        }
    }
}
