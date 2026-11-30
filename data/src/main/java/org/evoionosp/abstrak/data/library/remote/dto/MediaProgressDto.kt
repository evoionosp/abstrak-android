package org.evoionosp.abstrak.data.library.remote.dto
import com.google.gson.annotations.SerializedName

data class MediaProgressDto(
    @SerializedName("currentTime")
    val currentTime: Double? = null,
    @SerializedName("duration")
    val duration: Double? = null,
    @SerializedName("progress")
    val progress: Double? = null,
    @SerializedName("isFinished")
    val isFinished: Boolean? = null,
    @SerializedName("lastUpdate")
    val lastUpdate: Long? = null,
    @SerializedName("finishedAt")
    val finishedAt: Long? = null,
)

data class UpdateProgressRequestDto(
    @SerializedName("currentTime")
    val currentTime: Double,
    @SerializedName("duration")
    val duration: Double?,
    @SerializedName("progress")
    val progress: Double,
    @SerializedName("isFinished")
    val isFinished: Boolean,
    /** When the position was recorded (epoch millis); the server keeps it, and null lets it stamp its own time. */
    @SerializedName("lastUpdate")
    val lastUpdate: Long? = null,
    /** When a finishing save finished the book; the server keeps it, and null lets it stamp its own time. */
    @SerializedName("finishedAt")
    val finishedAt: Long? = null,
)
