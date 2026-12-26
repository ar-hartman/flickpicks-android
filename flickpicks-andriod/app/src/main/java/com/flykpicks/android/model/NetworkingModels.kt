package com.flykpicks.android.model

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

// Inventory and media wire DTOs. Field naming on the server is mixed camelCase/snake_case (no
// global strategy), so every key is mapped exactly as the backend emits it.

// MARK: Inventory (EP-039–043)

/**
 * A release's edition, or a copy's override of it. Since DEC-45 (2026-12-13) an edition has a
 * free-text [editionName] and any number of [editionTags] (`EditionTag` names, labelled by
 * EP-093) instead of one `editionType`.
 */
@JsonClass(generateAdapter = true)
data class EditionDTO(
    val editionName: String? = null,
    val editionTags: List<String>? = null,
    val studioLabel: String?,
    val regionCode: String?,
    val discCount: Int?,
    val outOfPrint: Boolean?,
)

@JsonClass(generateAdapter = true)
data class InventoryUnitDTO(
    /** Per-unit mutation key for the remove/update/seasons endpoints. */
    val mediaInventoryItemId: String,
    /** TV only; null or empty means the whole series. */
    val ownedSeasons: List<Int>?,
    val dateAdded: String?,
    val editionOverride: EditionDTO?,
    /** When EP-040 removed the copy (LIB-14); set only in EP-040b's list, null on an owned copy. */
    val noLongerOwnedAt: String? = null,
    /**
     * [com.flykpicks.android.model.enums.NoLongerOwnedReason] raw value, or null when the owner
     * gave none. Set only in EP-040b's list.
     */
    val noLongerOwnedReason: String? = null,
)

@JsonClass(generateAdapter = true)
data class InventoryCopyDTO(
    /** [com.flykpicks.android.model.enums.MediaFormat] raw value. */
    val format: String,
    /** [com.flykpicks.android.model.enums.ItemCondition] raw value. */
    val condition: String,
    val appraisalValue: Double,
    /** `DEFAULT` means not a real valuation. */
    val appraisalSource: String,
    val mediaReleaseId: String?,
    val releaseEdition: EditionDTO?,
    val units: List<InventoryUnitDTO>,
    val quantity: Int,
    /** The case's other formats, in tier order (LIB-11); empty for a single disc. */
    val alsoIncludes: List<String> = emptyList(),
    /**
     * `SCAN` when the copy was added with a scanned barcode, else `MANUAL` (LIB-10, DEC-33). A
     * scanned copy's format and edition are its release's: EP-041 refuses a different format
     * (`400 scanned_copy_locked`), and a wrong one is disputed (EP-029d).
     */
    val addedVia: String? = null,
    /** The caller's own open dispute of this copy's release (LIB-09), shown as under review. */
    val openDispute: BarcodeDisputeDTO? = null,
    /**
     * The discs the owner flagged gone from this case (LIB-14, DEC-34): a subset of [format] and
     * [alsoIncludes] in tier order, never all of them. Set with EP-041b on any copy.
     */
    val missingFormats: List<String> = emptyList(),
)

/**
 * The caller's open dispute of a barcode (`BarcodeDisputeDTO`): EP-029d's answer, the scan's
 * `yourDispute` and a library copy's `openDispute`. Only its filer ever sees it.
 */
@JsonClass(generateAdapter = true)
data class BarcodeDisputeDTO(
    val reviewId: String,
    /** The GTIN-14 form, which EP-029a and EP-029d both accept. */
    val upc: String,
    /** `OPEN` while it waits. A decided dispute isn't sent. */
    val status: String,
    /** `ReleaseField` names: what the dispute changes. */
    val fields: List<String> = emptyList(),
    val proposed: ReleaseValuesDTO? = null,
    val createdAt: String? = null,
    val updatedAt: String? = null,
)

/** What a dispute says its [BarcodeDisputeDTO.fields] are; the other fields are null. */
@JsonClass(generateAdapter = true)
data class ReleaseValuesDTO(
    val mediaItemFlyksID: String? = null,
    val title: String? = null,
    val mediaType: String? = null,
    val format: String? = null,
    val alsoIncludes: List<String>? = null,
    val editionName: String? = null,
    val editionTags: List<String>? = null,
    val studioLabel: String? = null,
    val regionCode: String? = null,
    val discCount: Int? = null,
    val seasons: List<Int>? = null,
    val outOfPrint: Boolean? = null,
)

/**
 * One object per owned title. Movie vs. TV is distinguished by [mediaType]; movie-only and
 * TV-only fields are optional.
 *
 * Since CLI-16 (2026-12-21) the server no longer sends `id`, `poster_path`, `backdrop_path`,
 * `adult`, `date_created` or `date_refreshed`. A copy's id is its unit's `mediaInventoryItemId`,
 * the title's is [mediaItemId], and images load from [posterUrl] and [backdropUrl].
 */
@JsonClass(generateAdapter = true)
data class InventoryTitleDTO(
    /** Catalog title id, equivalent to `flyksId` in search results. */
    val mediaItemId: String,
    @Json(name = "media_type") val mediaType: String,
    val overview: String?,
    val posterUrl: String?,
    /** The detail screen's backdrop: an absolute CDN URL, null when the provider has none. */
    val backdropUrl: String? = null,
    @Json(name = "original_language") val originalLanguage: String?,
    @Json(name = "genre_ids") val genreIds: List<Int>,
    val popularity: Double,
    @Json(name = "vote_average") val voteAverage: Double,
    @Json(name = "vote_count") val voteCount: Int,
    val copies: List<InventoryCopyDTO>,
    // Movie-only
    val title: String?,
    @Json(name = "original_title") val originalTitle: String?,
    @Json(name = "release_date") val releaseDate: String?,
    val video: Boolean?,
    // TV-only
    val name: String?,
    @Json(name = "original_name") val originalName: String?,
    @Json(name = "first_air_date") val firstAirDate: String?,
    @Json(name = "origin_country") val originCountry: List<String>?,
) {
    val isMovie: Boolean get() = mediaType == "movie"
    val displayTitle: String get() = (if (isMovie) title else name).orEmpty()

    /** 0 when the date is missing or malformed. */
    val releaseYear: Int
        get() = (if (isMovie) releaseDate else firstAirDate)?.take(4)?.toIntOrNull() ?: 0
}

/**
 * What every inventory mutation answers (DEC-40): the one title the change touched, with every
 * copy the user still owns of it. [title] is null, and sent as null, once no copy is left, which
 * only a removal does. Nothing else in the library changed.
 */
@JsonClass(generateAdapter = true)
data class InventoryMutationResponse(
    /** The title the change touched, also when [title] is null. */
    val mediaItemId: String,
    val title: InventoryTitleDTO?,
)

// MARK: TV seasons (EP-032) — GET /v1/media/tv/{flyksId}/seasons, bare array

@JsonClass(generateAdapter = true)
data class SeasonSummaryDTO(
    val seasonNumber: Int,
    val episodeCount: Int,
    val airDate: String?,
    val overview: String?,
    val voteAverage: Double,
)

// MARK: Search / recommendations (EP-029, EP-033–038)

/** No `id` on the wire since CLI-16: [flyksId] is the title's only id (CLI-37). */
@JsonClass(generateAdapter = true)
data class MediaMovieItemDTO(
    val flyksId: String,
    val title: String,
    val overview: String,
    @Json(name = "media_type") val mediaType: String,
    @Json(name = "original_language") val originalLanguage: String,
    @Json(name = "genre_ids") val genreIds: List<Int>,
    val popularity: Double,
    @Json(name = "release_date") val releaseDate: String,
    @Json(name = "vote_average") val voteAverage: Double,
    @Json(name = "vote_count") val voteCount: Int,
    val posterUrl: String?,
    /** The detail screen's backdrop: an absolute CDN URL, null when the provider has none. */
    val backdropUrl: String? = null,
    /**
     * Only on `GET v1/media/{flyksId}` (EP-030a, CLI-30): how many copies of the title the caller
     * owns, 0 for none. Absent from every list, and when the server couldn't count: unknown, not 0.
     */
    val ownedCopies: Int? = null,
)

@JsonClass(generateAdapter = true)
data class MediaTVItemDTO(
    val flyksId: String,
    val name: String,
    val overview: String,
    @Json(name = "media_type") val mediaType: String,
    @Json(name = "original_language") val originalLanguage: String,
    @Json(name = "genre_ids") val genreIds: List<Int>,
    val popularity: Double,
    @Json(name = "first_air_date") val firstAirDate: String,
    @Json(name = "vote_average") val voteAverage: Double,
    @Json(name = "vote_count") val voteCount: Int,
    val posterUrl: String?,
    /** As on [MediaMovieItemDTO]. */
    val backdropUrl: String? = null,
    /** As on [MediaMovieItemDTO]. */
    val ownedCopies: Int? = null,
)
