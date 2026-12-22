package com.flykpicks.android.service

import com.flykpicks.android.api.ApiError
import com.flykpicks.android.api.endpoints.BarcodeSubmission
import com.flykpicks.android.api.endpoints.EditionApi
import com.flykpicks.android.api.endpoints.EditionTagDTO
import com.flykpicks.android.api.endpoints.FlykSource
import com.flykpicks.android.api.endpoints.GenreApi
import com.flykpicks.android.api.endpoints.MediaApi
import com.flykpicks.android.api.endpoints.RecommendationsApi
import com.flykpicks.android.api.endpoints.SearchApi
import com.flykpicks.android.api.UserFacingError
import com.flykpicks.android.image.DiscPhoto
import com.flykpicks.android.model.EditionDTO
import com.flykpicks.android.model.MediaItemImpl
import com.flykpicks.android.model.SeasonSummaryDTO
import com.flykpicks.android.model.toMediaItemImpl
import com.flykpicks.android.util.GenreTranslator
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SearchService @Inject constructor(
    private val api: SearchApi,
    private val genres: GenreTranslator,
) {
    suspend fun fetchTitles(query: String): List<MediaItemImpl> =
        api.search(query).map { it.toMediaItemImpl(genres) }
}

/** The eight discovery rows. Malformed items are skipped rather than failing a row. */
@Singleton
class RecommendationsService @Inject constructor(
    private val api: RecommendationsApi,
    private val genres: GenreTranslator,
) {
    suspend fun popularMovies() = api.popularMovies().map { it.toMediaItemImpl(genres) }
    suspend fun topRatedMovies() = api.topRatedMovies().map { it.toMediaItemImpl(genres) }
    suspend fun inventoryMovies() = api.inventoryMovies().map { it.toMediaItemImpl(genres) }
    suspend fun searchHistoryMovies() = api.searchHistoryMovies().map { it.toMediaItemImpl(genres) }
    suspend fun popularTV() = api.popularTV().map { it.toMediaItemImpl(genres) }
    suspend fun topRatedTV() = api.topRatedTV().map { it.toMediaItemImpl(genres) }
    suspend fun inventoryTV() = api.inventoryTV().map { it.toMediaItemImpl(genres) }
    suspend fun searchHistoryTV() = api.searchHistoryTV().map { it.toMediaItemImpl(genres) }
}

/** Catalog reads for detail screens (iOS `AssetService`). */
@Singleton
class AssetService @Inject constructor(
    private val api: MediaApi,
    private val genres: GenreTranslator,
) {
    /** Every season of a series, including ones the user doesn't own. */
    suspend fun fetchSeasons(flyksId: String, source: String = FlykSource.LIBRARY_DETAIL): List<SeasonSummaryDTO> =
        api.seasons(flyksId, source)

    /** Attribution beacon for a detail view. Fire without blocking the screen on it. */
    suspend fun fetchMediaItem(flyksId: String, source: String): MediaItemImpl =
        api.mediaItem(flyksId, source).toMediaItemImpl(genres)
}

/** Loads `/v1/genres` into [GenreTranslator]. */
@Singleton
class GenreService @Inject constructor(
    private val api: GenreApi,
    private val genres: GenreTranslator,
) {
    /** Movie and TV tables are merged; their id spaces don't overlap. */
    suspend fun load() {
        val combined = buildMap {
            for (table in api.fetchGenres().values) {
                for ((id, name) in table) id.toIntOrNull()?.let { put(it, name) }
            }
        }
        genres.configure(combined)
    }
}

sealed class BarcodeServiceError(detail: String) : Exception(detail), UserFacingError {
    data object NoTMDBMatch : BarcodeServiceError("no_match") {
        override val userMessage
            get() = "No TMDB match found. Try adjusting the title or year and searching again."
    }

    data object UpstreamUnavailable : BarcodeServiceError("upstream_unavailable") {
        override val userMessage get() = "TMDB is temporarily unavailable. Please try again in a moment."
    }

    /** 400 `photo_required`: the barcode isn't on file, so the case's photos have to go with it. */
    data object PhotosRequired : BarcodeServiceError("photo_required") {
        override val userMessage
            get() = "This disc isn’t in our catalog yet. Add photos of the case’s front and back" +
                " (and of the discs, if there’s more than one) to submit it."
    }

    /** 400 `photo_unsupported_type`, `photo_dimensions_invalid` or `photo_unreadable`. */
    data class PhotoRejected(val code: String) : BarcodeServiceError(code) {
        override val userMessage
            get() = when (code) {
                "photo_dimensions_invalid" -> "One of the photos is too large or too small. Retake it and try again."
                "photo_unsupported_type" -> "One of the photos isn’t a JPEG or PNG. Retake it and try again."
                else -> "One of the photos couldn’t be read. Retake it and try again."
            }
    }

    /** 413: a photo over 5 MB, or over 16 MB in all. The app downscales, so this is rare. */
    data object PhotosTooLarge : BarcodeServiceError("upload_too_large") {
        override val userMessage get() = "The photos are too large to send. Retake them and try again."
    }

    /** 400 `invalid_edition_name`, `invalid_studio_label`, `invalid_edition_tag` or `invalid_disc_count`. */
    data class InvalidEdition(val code: String) : BarcodeServiceError(code) {
        override val userMessage
            get() = when (code) {
                "invalid_edition_name" -> "The edition name can’t hold a link or unusual characters, and can be up to 120 characters."
                "invalid_studio_label" -> "The label can’t hold a link or unusual characters, and can be up to 100 characters."
                "invalid_disc_count" -> "The number of discs has to be from 1 to 999."
                else -> "One of the edition tags isn’t one we know. Pick the tags again and resubmit."
            }
    }

    /** 503 `server_busy`: too many photos being processed; worth retrying in a few seconds. */
    data object ServerBusy : BarcodeServiceError("server_busy") {
        override val userMessage get() = "We’re busy processing photos right now. Try again in a few seconds."
    }
}

/** What a barcode resolves to: the catalog title, and the release's edition (DEC-45). */
data class ScannedRelease(val item: MediaItemImpl, val edition: EditionDTO?)

/** The case's photos for a submission (DEC-45). [discs] is needed for more than one disc. */
data class SubmissionPhotos(val front: DiscPhoto?, val back: DiscPhoto?, val discs: DiscPhoto? = null) {
    internal fun parts(): List<MultipartBody.Part> = listOfNotNull(
        front?.let { part("front", it) },
        back?.let { part("back", it) },
        discs?.let { part("discs", it) },
    )

    private fun part(name: String, photo: DiscPhoto): MultipartBody.Part {
        val extension = if (photo.mimeType == "image/png") "png" else "jpg"
        return MultipartBody.Part.createFormData(name, "$name.$extension", photo.bytes.toRequestBody(photo.mimeType.toMediaType()))
    }

    companion object {
        val NONE = SubmissionPhotos(null, null)
    }
}

/**
 * UPC lookup and unknown-title submission (EP-029a/b). Titles are mapped with the genre table,
 * so load it first.
 */
@Singleton
class BarcodeService @Inject constructor(
    private val api: MediaApi,
    private val genres: GenreTranslator,
) {
    /** Null when no title is mapped to the barcode (404); the UI then offers the submission form. */
    suspend fun lookupBarcode(upc: String): ScannedRelease? =
        try {
            val answer = api.barcode(upc)
            answer.item?.let { ScannedRelease(it.toMediaItemImpl(genres), answer.edition) }
        } catch (e: ApiError.Http) {
            if (e.status == 404) null else throw e
        }

    /**
     * The backend matches the submission against TMDB and returns the enriched title. Sent as
     * multipart with [photos], which a barcode not on file needs (DEC-45); a barcode already on
     * file is answered without them.
     */
    suspend fun submitUnknownTitle(submission: BarcodeSubmission, photos: SubmissionPhotos): MediaItemImpl =
        mapHttpErrors({
            when {
                it.status == 422 && it.serverCode == "no_match" -> BarcodeServiceError.NoTMDBMatch
                it.status == 502 -> BarcodeServiceError.UpstreamUnavailable
                it.status == 503 -> BarcodeServiceError.ServerBusy
                it.status == 413 -> BarcodeServiceError.PhotosTooLarge
                it.status == 400 -> when (val code = it.serverCode) {
                    "photo_required" -> BarcodeServiceError.PhotosRequired
                    "photo_unsupported_type", "photo_dimensions_invalid", "photo_unreadable" ->
                        BarcodeServiceError.PhotoRejected(code)
                    "invalid_edition_name", "invalid_studio_label", "invalid_edition_tag", "invalid_disc_count" ->
                        BarcodeServiceError.InvalidEdition(code)
                    else -> null
                }
                else -> null
            }
        }) { api.submitTitle(submission, photos.parts()).item.toMediaItemImpl(genres) }
}

/** What the edition form offers: the tags (EP-093) and studio label suggestions (EP-092). */
@Singleton
class EditionService @Inject constructor(private val api: EditionApi) {
    suspend fun editionTags(): List<EditionTagDTO> = api.editionTags()

    /** Approved label names for [query], best first. Empty for a blank query, without a request. */
    suspend fun labelSuggestions(query: String): List<String> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        return api.labels(trimmed).items.map { it.name }
    }
}
