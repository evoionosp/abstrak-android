package org.evoionosp.abstrak.data.stats.local
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import org.evoionosp.abstrak.domain.stats.model.ListeningSession
import org.evoionosp.abstrak.domain.stats.repository.ListeningSessionStore

@Entity(tableName = "listening_sessions")
data class ListeningSessionEntity(
    @PrimaryKey val id: String,
    val libraryId: String,
    val audiobookId: String,
    /** The day it counts for where the device was: `2026-12-29`. */
    val date: String,
    val startedAtMillis: Long,
    val updatedAtMillis: Long,
    val startSeconds: Double,
    val currentSeconds: Double,
    val listenedMillis: Long,
)

@Dao
interface ListeningSessionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(session: ListeningSessionEntity)

    @Query("SELECT * FROM listening_sessions ORDER BY startedAtMillis")
    suspend fun getAll(): List<ListeningSessionEntity>

    @Query("SELECT * FROM listening_sessions ORDER BY startedAtMillis")
    fun observeAll(): Flow<List<ListeningSessionEntity>>

    @Query("DELETE FROM listening_sessions WHERE id IN (:ids)")
    suspend fun delete(ids: List<String>)
}

class ListeningSessionStoreImpl
    @Inject
    constructor(
        private val dao: ListeningSessionDao,
    ) : ListeningSessionStore {
        override suspend fun put(session: ListeningSession) =
            dao.upsert(
                with(session) {
                    ListeningSessionEntity(
                        id = id,
                        libraryId = libraryId,
                        audiobookId = audiobookId,
                        date = date.toString(),
                        startedAtMillis = startedAtMillis,
                        updatedAtMillis = updatedAtMillis,
                        startSeconds = startSeconds,
                        currentSeconds = currentSeconds,
                        listenedMillis = listenedMillis,
                    )
                },
            )

        override suspend fun getAll(): List<ListeningSession> = dao.getAll().map { it.toDomain() }
    }

internal fun ListeningSessionEntity.toDomain() =
    ListeningSession(
        id = id,
        libraryId = libraryId,
        audiobookId = audiobookId,
        date = LocalDate.parse(date),
        startedAtMillis = startedAtMillis,
        updatedAtMillis = updatedAtMillis,
        startSeconds = startSeconds,
        currentSeconds = currentSeconds,
        listenedMillis = listenedMillis,
    )
