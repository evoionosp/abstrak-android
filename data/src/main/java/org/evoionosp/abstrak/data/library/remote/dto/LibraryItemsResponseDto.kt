package org.evoionosp.abstrak.data.library.remote.dto
import com.google.gson.annotations.SerializedName

data class LibraryItemsResponseDto(
    @SerializedName(value = "results", alternate = ["libraryItems", "items"])
    val results: List<LibraryItemDto>? = null,
)

data class LibraryItemDto(
    @SerializedName("id")
    val id: String? = null,
    @SerializedName("libraryId")
    val libraryId: String? = null,
    @SerializedName("mediaType")
    val mediaType: String? = null,
    @SerializedName("media")
    val media: LibraryItemMediaDto? = null,
    @SerializedName("progressLastUpdate")
    val progressLastUpdateMillis: Long? = null,
    @SerializedName("userMediaProgress")
    val userMediaProgress: UserMediaProgressDto? = null,
    /** Every file of the item together, in bytes. */
    @SerializedName("size")
    val size: Long? = null,
)

data class UserMediaProgressDto(
    @SerializedName("currentTime")
    val currentTime: Double? = null,
    @SerializedName("duration")
    val duration: Double? = null,
    @SerializedName("isFinished")
    val isFinished: Boolean? = null,
)

data class LibraryItemMediaDto(
    @SerializedName("duration")
    val durationInSeconds: Float? = null,
    @SerializedName("numTracks")
    val numTracks: Int? = null,
    @SerializedName("chapters")
    val chapters: List<ChapterDto>? = null,
    @SerializedName("tracks")
    val tracks: List<AudioTrackDto>? = null,
    @SerializedName("metadata")
    val metadata: LibraryItemMetadataDto? = null,
    /** What the book takes on the server, in bytes: its audio files, and its ebook file if it has one. */
    @SerializedName("size")
    val size: Long? = null,
)

data class LibraryItemMetadataDto(
    @SerializedName("title")
    val title: String? = null,
    /** The authors as the book credits them, joined: "Terry Pratchett, Neil Gaiman". */
    @SerializedName(value = "authorName", alternate = ["author"])
    val authorName: String? = null,
    /**
     * The same names last name first, "Pratchett, Terry, Gaiman, Neil". Its own field: as an
     * alternate name of [authorName], which it follows in the server's JSON, it would replace it.
     */
    @SerializedName("authorNameLF")
    val authorNameLF: String? = null,
    @SerializedName("description")
    val description: String? = null,
    @SerializedName("descriptionPlain")
    val descriptionPlain: String? = null,
    @SerializedName("seriesName")
    val seriesName: String? = null,
    @SerializedName("series")
    val series: List<SeriesDto>? = null,
    @SerializedName("subtitle")
    val subtitle: String? = null,
    @SerializedName("narrators")
    val narrators: List<String>? = null,
    @SerializedName("narratorName")
    val narratorName: String? = null,
    @SerializedName("genres")
    val genres: List<String>? = null,
    @SerializedName("publishedYear")
    val publishedYear: String? = null,
    @SerializedName("language")
    val language: String? = null,
)

data class SeriesDto(
    @SerializedName("name")
    val name: String? = null,
    @SerializedName("sequence")
    val sequence: String? = null,
)

data class ChapterDto(
    @SerializedName("title")
    val title: String? = null,
    @SerializedName(value = "start", alternate = ["startTime", "startOffset"])
    val startInSeconds: Float? = null,
    @SerializedName(value = "end", alternate = ["endTime", "endOffset"])
    val endInSeconds: Float? = null,
)

data class AudioTrackDto(
    @SerializedName("index")
    val index: Int? = null,
    @SerializedName("startOffset")
    val startOffsetInSeconds: Float? = null,
    @SerializedName("duration")
    val durationInSeconds: Float? = null,
    @SerializedName("title")
    val title: String? = null,
    @SerializedName("contentUrl")
    val contentUrl: String? = null,
    @SerializedName("mimeType")
    val mimeType: String? = null,
)
