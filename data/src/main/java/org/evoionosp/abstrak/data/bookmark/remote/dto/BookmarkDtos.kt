package org.evoionosp.abstrak.data.bookmark.remote.dto

import com.google.gson.annotations.SerializedName

/** The part of `GET /api/me` (the signed-in user) that carries their bookmarks, every book's. */
data class MeBookmarksDto(
    @SerializedName("bookmarks")
    val bookmarks: List<BookmarkDto>? = null,
)

data class BookmarkDto(
    @SerializedName("libraryItemId")
    val libraryItemId: String? = null,
    @SerializedName("title")
    val title: String? = null,
    @SerializedName("time")
    val time: Double? = null,
    @SerializedName("createdAt")
    val createdAt: Long? = null,
)

data class BookmarkRequestDto(
    @SerializedName("time")
    val time: Double,
    @SerializedName("title")
    val title: String,
)
