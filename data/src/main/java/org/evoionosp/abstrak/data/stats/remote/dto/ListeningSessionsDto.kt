package org.evoionosp.abstrak.data.stats.remote.dto
import com.google.gson.annotations.SerializedName

/** What `POST /api/session/local-all` takes: listening that happened on this device. */
data class ListeningSessionsRequestDto(
    @SerializedName("deviceInfo")
    val deviceInfo: DeviceInfoDto,
    @SerializedName("sessions")
    val sessions: List<ListeningSessionDto>,
)

data class DeviceInfoDto(
    @SerializedName("deviceId")
    val deviceId: String,
    @SerializedName("clientName")
    val clientName: String,
    @SerializedName("clientVersion")
    val clientVersion: String,
    @SerializedName("manufacturer")
    val manufacturer: String,
    @SerializedName("model")
    val model: String,
    @SerializedName("sdkVersion")
    val sdkVersion: String,
)

data class ListeningSessionDto(
    @SerializedName("id")
    val id: String,
    @SerializedName("libraryId")
    val libraryId: String,
    @SerializedName("libraryItemId")
    val libraryItemId: String,
    @SerializedName("mediaType")
    val mediaType: String,
    @SerializedName("displayTitle")
    val displayTitle: String,
    @SerializedName("displayAuthor")
    val displayAuthor: String,
    @SerializedName("mediaMetadata")
    val mediaMetadata: MediaMetadataDto?,
    @SerializedName("playMethod")
    val playMethod: Int,
    @SerializedName("mediaPlayer")
    val mediaPlayer: String,
    @SerializedName("date")
    val date: String,
    @SerializedName("dayOfWeek")
    val dayOfWeek: String,
    @SerializedName("timeListening")
    val timeListening: Long,
    @SerializedName("startTime")
    val startTime: Double,
    @SerializedName("currentTime")
    val currentTime: Double,
    @SerializedName("startedAt")
    val startedAt: Long,
    @SerializedName("updatedAt")
    val updatedAt: Long,
) {
    data class MediaMetadataDto(
        @SerializedName("title")
        val title: String,
        @SerializedName("authorName")
        val authorName: String,
    )
}

data class ListeningSessionsResponseDto(
    @SerializedName("results")
    val results: List<ResultDto>? = null,
) {
    data class ResultDto(
        @SerializedName("id")
        val id: String? = null,
        @SerializedName("success")
        val success: Boolean? = null,
    )
}
