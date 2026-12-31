package org.evoionosp.abstrak.data.stats.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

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
