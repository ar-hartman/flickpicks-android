package com.flykpicks.android.api.endpoints

import com.flykpicks.android.api.json.Lenient
import com.flykpicks.android.model.BarcodeDisputeDTO
import com.flykpicks.android.model.EditionDTO
import com.flykpicks.android.model.MediaItem
import com.flykpicks.android.model.MediaMovieItemDTO
import com.flykpicks.android.model.MediaTVItemDTO
import com.flykpicks.android.model.SeasonSummaryDTO
import com.squareup.moshi.JsonClass
import okhttp3.MultipartBody
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Headers
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query

interface SearchApi {
    /** Lenient: a malformed result is skipped instead of failing the search (ios-gaps.md G15). */
    @Lenient
    @Headers(FlykSource.HEADER + ": " + FlykSource.SEARCH_RESULTS)
    @GET("v1/search")
    suspend fun search(@Query("query") query: String): List<MediaItem>
}

/** Recommendation rows. Lenient like iOS `LenientArray`: bad items are skipped. */
interface RecommendationsApi {
    @Lenient
    @Headers(FlykSource.HEADER + ": " + FlykSource.POPULAR_MOVIES)
    @GET("v1/users/recommendations/movies/popular")
    suspend fun popularMovies(): List<MediaMovieItemDTO>

    @Lenient
    @Headers(FlykSource.HEADER + ": " + FlykSource.TOP_RATED_MOVIES)
    @GET("v1/users/recommendations/movies/topRated")
    suspend fun topRatedMovies(): List<MediaMovieItemDTO>

    @Lenient
    @Headers(FlykSource.HEADER + ": " + FlykSource.INVENTORY_MOVIES)
    @GET("v1/users/recommendations/movies/inventory")
    suspend fun inventoryMovies(): List<MediaMovieItemDTO>

    @Lenient
    @Headers(FlykSource.HEADER + ": " + FlykSource.SEARCH_HISTORY_MOVIES)
    @GET("v1/users/recommendations/movies/searchHistory")
    suspend fun searchHistoryMovies(): List<MediaMovieItemDTO>

    @Lenient
    @Headers(FlykSource.HEADER + ": " + FlykSource.POPULAR_TV)
    @GET("v1/users/recommendations/tv/popular")
    suspend fun popularTV(): List<MediaTVItemDTO>

    @Lenient
    @Headers(FlykSource.HEADER + ": " + FlykSource.TOP_RATED_TV)
    @GET("v1/users/recommendations/tv/topRated")
    suspend fun topRatedTV(): List<MediaTVItemDTO>

    @Lenient
    @Headers(FlykSource.HEADER + ": " + FlykSource.INVENTORY_TV)
    @GET("v1/users/recommendations/tv/inventory")
    suspend fun inventoryTV(): List<MediaTVItemDTO>

    @Lenient
    @Headers(FlykSource.HEADER + ": " + FlykSource.SEARCH_HISTORY_TV)
    @GET("v1/users/recommendations/tv/searchHistory")
    suspend fun searchHistoryTV(): List<MediaTVItemDTO>
}

/** Catalog lookups not tied to the user's library. */
interface MediaApi {
    /** EP-032: every season of a series, including ones the user doesn't own. */
    @GET("v1/media/tv/{flyksId}/seasons")
    suspend fun seasons(
        @Path("flyksId") flyksId: String,
        @Header(FlykSource.HEADER) source: String,
    ): List<SeasonSummaryDTO>

    /** Attribution beacon + convenience read. Fire-and-forget from detail screens. */
    @GET("v1/media/{flyksId}")
    suspend fun mediaItem(
        @Path("flyksId") flyksId: String,
        @Header(FlykSource.HEADER) source: String,
    ): MediaItem

    /** EP-029a. The raw scanner string; the server normalizes it. 404 = no title is mapped to it yet. */
    @Headers(FlykSource.HEADER + ": " + FlykSource.SEARCH_BARCODE)
    @GET("v1/search/barcode")
    suspend fun barcode(@Query("upc") upc: String): BarcodeLookupResponse

    /**
     * EP-029b, after a 404 above: the form as JSON part `submission`, and the case's photos as
     * image parts `front`, `back` and, for more than one disc, `discs` (DEC-45). 422 `no_match`,
     * 502 `upstream_error`, 400 for a missing or unusable photo or edition field, 413 too large,
     * 503 `server_busy`.
     */
    @Multipart
    @POST("v1/media/submissions")
    suspend fun submitTitle(
        @Part("submission") submission: BarcodeSubmission,
        @Part photos: List<MultipartBody.Part>,
    ): BarcodeSubmissionResponse

    /**
     * EP-029d (LIB-09, DEC-32): "these details are wrong". Sends the fields the user changed;
     * filing again replaces the caller's open dispute of the barcode. 422 `no_change`,
     * `season_not_found` or `no_match`; 404 when the barcode has no release; 400 for a field
     * the server refused; 429 and 502 only for a title named in words.
     */
    @POST("v1/search/barcode/disputes")
    suspend fun disputeBarcode(@Body request: BarcodeDisputeRequest): BarcodeDisputeDTO

    /**
     * EP-030b (LIB-12): every release on file for a title. The dispute form reads a release's
     * seasons and barcode here, which the scan's answer and a copy don't carry (CLI-60).
     */
    @GET("v1/media/{flyksId}/releases")
    suspend fun releases(@Path("flyksId") flyksId: String): List<TitleReleaseDTO>
}

/**
 * What a barcode resolves to (EP-029a): the title, and the release's formats and edition
 * (DEC-45). Since DEP-16 the title comes in an envelope; before, the body was the bare title.
 * `item` was null only in answers to DEP-16's flags, which are gone.
 *
 * Since LIB-09 (DEC-32) the release is what its first submitter said ([status] `PROVISIONAL`)
 * or what an admin decided (`VERIFIED`), and [yourDispute] is the caller's own open dispute of
 * it, never anyone else's (CLI-60).
 */
@JsonClass(generateAdapter = true)
data class BarcodeLookupResponse(
    val item: MediaItem?,
    val edition: EditionDTO? = null,
    /** `MediaFormat` raw value: the release's main disc. `UNKNOWN` while nobody has named one. */
    val format: String? = null,
    /** The case's other formats, in tier order (LIB-11); empty for a single disc. */
    val alsoIncludes: List<String> = emptyList(),
    /** `PROVISIONAL` or `VERIFIED`. */
    val status: String? = null,
    val yourDispute: BarcodeDisputeDTO? = null,
)

/** EP-029b's `submission` part (`MediaSubmissionRequest`). Absent fields are left out of the JSON. */
@JsonClass(generateAdapter = true)
data class BarcodeSubmission(
    val upc: String,
    val title: String,
    /** `movie` or `tv`. */
    val mediaType: String,
    val year: Int? = null,
    val season: Int? = null,
    /** `MediaFormat.raw`. */
    val format: String? = null,
    /**
     * `MediaFormat.raw` values: the case's other formats, from "Anything else in the case?"
     * (LIB-11). Left out with no [format]; `[]` for "No".
     */
    val alsoIncludes: List<String>? = null,
    /** As printed on the case; free text, at most 120 characters. */
    val editionName: String? = null,
    /** `EditionTag` names from EP-093; null when none is picked. */
    val editionTags: List<String>? = null,
    /** Any text, at most 100 characters; EP-092 only suggests. */
    val studioLabel: String? = null,
    /** 1 to 999. More than one needs the `discs` photo. */
    val discCount: Int? = null,
)

@JsonClass(generateAdapter = true)
data class BarcodeSubmissionResponse(val item: MediaItem)

/**
 * EP-029d's body (`BarcodeDisputeRequest`). A null field is left out of the JSON and isn't
 * disputed; `""` or an empty list says the release should have none.
 */
@JsonClass(generateAdapter = true)
data class BarcodeDisputeRequest(
    /** The raw scanner string, or a dispute's `upc`; the server normalizes either. */
    val upc: String,
    /** The right title, named outright; it wins over [title] and searches nothing. */
    val mediaItemFlyksID: String? = null,
    /** The right title in words, as printed on the case. Costs a search (DEC-08). */
    val title: String? = null,
    /** `movie` or `tv`; sent with [title]. */
    val mediaType: String? = null,
    /** A hint with [title]. */
    val year: Int? = null,
    /** `MediaFormat.raw`, never `UNKNOWN`. */
    val format: String? = null,
    /** `MediaFormat.raw` values: the case's other formats. */
    val alsoIncludes: List<String>? = null,
    val editionName: String? = null,
    val editionTags: List<String>? = null,
    val studioLabel: String? = null,
    /** At most 16 characters. */
    val regionCode: String? = null,
    /** 1 to 999. */
    val discCount: Int? = null,
    /** The seasons the release holds, as numbers 0 to 200. None on a movie. */
    val seasons: List<Int>? = null,
    val outOfPrint: Boolean? = null,
)

/** One release of a title (EP-030b's `TitleReleaseDTO`). */
@JsonClass(generateAdapter = true)
data class TitleReleaseDTO(
    val mediaReleaseId: String,
    /** As the case prints it: 12 digits for a UPC-A, 13 for an EAN-13. */
    val upc: String,
    val format: String,
    val alsoIncludes: List<String> = emptyList(),
    val status: String? = null,
    val edition: EditionDTO? = null,
    /** Ascending; empty for a movie and when the release's seasons aren't known. */
    val seasons: List<Int> = emptyList(),
)

/** What the edition form offers (LIB-07, DEC-45). */
interface EditionApi {
    /** EP-092: approved studio labels for what has been typed, best first. */
    @GET("v1/labels")
    suspend fun labels(@Query("q") query: String, @Query("limit") limit: Int? = null): StudioLabelSuggestions

    /** EP-093: every edition tag, in the order the form shows them. Changes only with a deploy. */
    @GET("v1/editions/tags")
    suspend fun editionTags(): List<EditionTagDTO>
}

@JsonClass(generateAdapter = true)
data class StudioLabelSuggestions(val items: List<StudioLabelSuggestion>)

@JsonClass(generateAdapter = true)
data class StudioLabelSuggestion(val labelId: String, val name: String)

/**
 * One edition tag. [group] is `PACKAGING`, `CUT` or `RELEASE`. [keywords] are folded phrases
 * that suggest the tag when an edition name holds one as whole words.
 */
@JsonClass(generateAdapter = true)
data class EditionTagDTO(
    val tag: String,
    val label: String,
    val group: String,
    val keywords: List<String> = emptyList(),
)

interface GenreApi {
    /** `{ "movie": { "28": "Action" }, "tv": { "10759": "Action & Adventure" } }` */
    @GET("v1/genres")
    suspend fun fetchGenres(): Map<String, Map<String, String>>
}
