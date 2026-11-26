package org.evoionosp.abstrak.data.library.remote.api
import org.evoionosp.abstrak.data.bookmark.remote.dto.BookmarkDto
import org.evoionosp.abstrak.data.bookmark.remote.dto.BookmarkRequestDto
import org.evoionosp.abstrak.data.bookmark.remote.dto.MeBookmarksDto
import org.evoionosp.abstrak.data.library.remote.dto.LibrariesResponseDto
import org.evoionosp.abstrak.data.library.remote.dto.LibraryItemsResponseDto
import org.evoionosp.abstrak.data.library.remote.dto.MediaProgressDto
import org.evoionosp.abstrak.data.library.remote.dto.PersonalizedShelfDto
import org.evoionosp.abstrak.data.library.remote.dto.UpdateProgressRequestDto
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

interface AudiobookshelfLibraryApiService {
    @GET("api/libraries")
    suspend fun libraries(
        @Header("Authorization") authorization: String,
    ): LibrariesResponseDto

    @GET("api/libraries/{libraryId}/items")
    suspend fun libraryItems(
        @Header("Authorization") authorization: String,
        @Path("libraryId") libraryId: String,
        @Query("limit") limit: Int = 0,
        @Query("page") page: Int = 0,
        @Query("minified") minified: Int = 1,
        @Query("collapseseries") collapseSeries: Int = 0,
    ): LibraryItemsResponseDto

    @GET("api/items/{itemId}")
    suspend fun item(
        @Header("Authorization") authorization: String,
        @Path("itemId") itemId: String,
        @Query("expanded") expanded: Int = 1,
    ): org.evoionosp.abstrak.data.library.remote.dto.LibraryItemDto

    @GET("api/libraries/{libraryId}/personalized")
    suspend fun personalized(
        @Header("Authorization") authorization: String,
        @Path("libraryId") libraryId: String,
    ): List<PersonalizedShelfDto>

    @GET("api/me/items-in-progress")
    suspend fun itemsInProgress(
        @Header("Authorization") authorization: String,
        @Query("limit") limit: Int = 50,
    ): LibraryItemsResponseDto

    @GET("api/me/progress/{itemId}")
    suspend fun mediaProgress(
        @Header("Authorization") authorization: String,
        @Path("itemId") itemId: String,
    ): MediaProgressDto

    /** The signed-in user; only their bookmarks, every book's, are read from it. */
    @GET("api/me")
    suspend fun meBookmarks(
        @Header("Authorization") authorization: String,
    ): MeBookmarksDto

    /** Creates a bookmark, or retitles the one the item already has at that time. */
    @POST("api/me/item/{itemId}/bookmark")
    suspend fun createBookmark(
        @Header("Authorization") authorization: String,
        @Path("itemId") itemId: String,
        @Body body: BookmarkRequestDto,
    ): BookmarkDto

    @PATCH("api/me/item/{itemId}/bookmark")
    suspend fun updateBookmark(
        @Header("Authorization") authorization: String,
        @Path("itemId") itemId: String,
        @Body body: BookmarkRequestDto,
    ): BookmarkDto

    @DELETE("api/me/item/{itemId}/bookmark/{time}")
    suspend fun deleteBookmark(
        @Header("Authorization") authorization: String,
        @Path("itemId") itemId: String,
        @Path("time") time: String,
    ): Response<Unit>

    @PATCH("api/me/progress/{itemId}")
    suspend fun updateMediaProgress(
        @Header("Authorization") authorization: String,
        @Path("itemId") itemId: String,
        @Body body: UpdateProgressRequestDto,
    ): Response<Unit>
}
