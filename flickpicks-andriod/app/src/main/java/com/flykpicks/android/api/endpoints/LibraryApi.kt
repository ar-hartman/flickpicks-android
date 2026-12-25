package com.flykpicks.android.api.endpoints

import com.flykpicks.android.model.InventoryMutationResponse
import com.flykpicks.android.model.InventoryTitleDTO
import com.flykpicks.android.model.PaginatedResponse
import com.squareup.moshi.JsonClass
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Headers
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

private const val LIBRARY_SOURCE = FlykSource.HEADER + ": " + FlykSource.LIBRARY_DETAIL

/**
 * Inventory endpoints. A mutation answers only the title it changed (DEC-40), never the library:
 * see [InventoryMutationResponse].
 */
interface LibraryApi {
    /** One page of titles; pages are 1-based. The server defaults to 20 per page and caps [limit] at 100. */
    @Headers(LIBRARY_SOURCE)
    @GET("v1/users/inventory/media")
    suspend fun fetchLibrary(@Query("page") page: Int, @Query("limit") limit: Int): PaginatedResponse<InventoryTitleDTO>

    /**
     * One owned title, in the shape [fetchLibrary] lists it. The server counts this request as the
     * title's view from the library (`detailContext` LIBRARY, DEC-19, CLI-59), so the library's
     * title screen calls it once per open, and no other screen calls it. 404 `not_found` once no
     * copy of the title is owned. [source] is where the screen was opened from:
     * [FlykSource.LIBRARY_DETAIL], or [FlykSource.COLLECTION_INSIGHTS] for a most-valuable copy.
     */
    @GET("v1/users/inventory/media/{mediaItemId}")
    suspend fun fetchTitle(
        @Path("mediaItemId") mediaItemId: String,
        @Header(FlykSource.HEADER) source: String,
    ): InventoryTitleDTO

    @Headers(LIBRARY_SOURCE)
    @POST("v1/users/inventory/media/add")
    suspend fun addItem(@Body body: AddMediaItemToLibraryPayload): InventoryMutationResponse

    @Headers(LIBRARY_SOURCE)
    @POST("v1/users/inventory/media/remove")
    suspend fun removeItem(@Body body: RemoveMediaItemPayload): InventoryMutationResponse

    @Headers(LIBRARY_SOURCE)
    @PUT("v1/users/inventory/media/update")
    suspend fun updateItem(@Body body: UpdateInventoryItemPayload): InventoryMutationResponse

    /** An empty [UpdateOwnedSeasonsPayload.ownedSeasons] is a 400; see the payload docs. */
    @Headers(LIBRARY_SOURCE)
    @PUT("v1/users/inventory/media/seasons")
    suspend fun updateSeasons(@Body body: UpdateOwnedSeasonsPayload): InventoryMutationResponse
}

/** For TV, pass [ownedSeasons] + [selectAllSeasons]; the backend ignores both for movies. */
@JsonClass(generateAdapter = true)
data class AddMediaItemToLibraryPayload(
    val mediaItemFlyksID: String,
    val format: String,
    val condition: String,
    val ownedSeasons: List<Int>? = null,
    val selectAllSeasons: Boolean = true,
    /**
     * `MediaFormat.raw` values: the case's other formats, from "Anything else in the case?"
     * (LIB-11, DEC-34). Null or empty: nothing else is in the case. Never `UNKNOWN`, and none
     * with an `UNKNOWN` [format] (`400 invalid_format`).
     */
    val alsoIncludes: List<String>? = null,
)

/** [mediaInventoryItemID] is the per-unit id, not the catalog title id. */
@JsonClass(generateAdapter = true)
data class RemoveMediaItemPayload(val mediaInventoryItemID: String)

@JsonClass(generateAdapter = true)
data class UpdateInventoryItemPayload(
    val mediaInventoryItemID: String,
    val format: String,
    val condition: String,
    /**
     * The case's other formats (LIB-11). Null leaves it out, which keeps the copy's; `[]` clears
     * it. Always null on a scanned copy: a different list there is `400 scanned_copy_locked`.
     */
    val alsoIncludes: List<String>? = null,
)

/**
 * Never send an empty [ownedSeasons] (400). To drop the last season, remove the unit; to
 * restore whole-series ownership, send [selectAllSeasons] = true.
 */
@JsonClass(generateAdapter = true)
data class UpdateOwnedSeasonsPayload(
    val mediaInventoryItemID: String,
    val ownedSeasons: List<Int>?,
    val selectAllSeasons: Boolean,
)
