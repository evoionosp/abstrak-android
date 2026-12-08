package org.evoionosp.abstrak.data.library.remote.dto
import com.google.gson.annotations.SerializedName

/** What `GET /api/me` says of the user: the progress of everything they have started, with its record each. */
data class MeProgressDto(
    @SerializedName("mediaProgress")
    val mediaProgress: List<MediaProgressDto>? = null,
)

/** A progress record as Audiobookshelf sends it; its `lastUpdate` is when the record was last updated. */
data class MediaProgressDto(
    @SerializedName("libraryItemId")
    val libraryItemId: String? = null,
    /** Set for a podcast episode's record, which isn't a book's. */
    @SerializedName("episodeId")
    val episodeId: String? = null,
    @SerializedName("mediaItemType")
    val mediaItemType: String? = null,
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
    /** Taken off Continue Listening; the server puts it back once the place moves. */
    @SerializedName("hideFromContinueListening")
    val hideFromContinueListening: Boolean? = null,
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
