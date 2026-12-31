package org.evoionosp.abstrak.data.stats.local

import androidx.room.Entity
import androidx.room.PrimaryKey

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
