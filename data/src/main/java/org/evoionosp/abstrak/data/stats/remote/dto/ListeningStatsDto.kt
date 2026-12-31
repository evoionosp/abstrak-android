package org.evoionosp.abstrak.data.stats.remote.dto
import com.google.gson.annotations.SerializedName

/** What `GET /api/me/listening-stats` says: every listening session of the user added up, in seconds. */
data class ListeningStatsDto(
    @SerializedName("totalTime")
    val totalTime: Double? = null,
    /** The days listened to, by date: `2026-12-29`. */
    @SerializedName("days")
    val days: Map<String, Double?>? = null,
)
