package org.evoionosp.abstrak.data.library.local.entity
import androidx.room.Entity
import androidx.room.PrimaryKey

/** [status] is a [Status]'s name, and [error] a `CatalogError`'s. */
@Entity(tableName = "library_sync_state")
data class LibrarySyncStateEntity(
    @PrimaryKey val libraryId: String,
    val status: String,
    val lastSyncedAtMillis: Long?,
    val error: String?,
) {
    enum class Status {
        SYNCING,
        SUCCESS,

        /** A sync failed with books on the device. */
        STALE,

        /** A sync failed with none. */
        FAILED,
    }
}
