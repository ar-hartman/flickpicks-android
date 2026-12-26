package com.flykpicks.android.service

import com.flykpicks.android.api.ApiError
import com.flykpicks.android.api.UserFacingError
import com.flykpicks.android.api.endpoints.AddMediaItemToLibraryPayload
import com.flykpicks.android.api.endpoints.FlykSource
import com.flykpicks.android.api.endpoints.LibraryApi
import com.flykpicks.android.api.endpoints.RemoveMediaItemPayload
import com.flykpicks.android.api.endpoints.RestoreInventoryItemPayload
import com.flykpicks.android.api.endpoints.UpdateMissingFormatsPayload
import com.flykpicks.android.api.endpoints.UpdateInventoryItemPayload
import com.flykpicks.android.api.endpoints.UpdateOwnedSeasonsPayload
import com.flykpicks.android.model.InventoryTitleDTO
import com.flykpicks.android.model.LibraryItemImpl
import com.flykpicks.android.model.LibraryTitleChange
import com.flykpicks.android.model.PreviouslyOwnedTitle
import com.flykpicks.android.model.toPreviouslyOwned
import com.flykpicks.android.model.enums.ItemCondition
import com.flykpicks.android.model.enums.MediaFormat
import com.flykpicks.android.model.enums.NoLongerOwnedReason
import com.flykpicks.android.model.toLibraryItems
import com.flykpicks.android.model.toTitleChange
import com.flykpicks.android.util.GenreTranslator
import javax.inject.Inject
import javax.inject.Singleton

/** Why an add (EP-039) was refused, in the app's words (iOS `LibraryChangeError`, CLI-27, CLI-62). */
sealed class LibraryAddError(detail: String) : Exception(detail), UserFacingError {
    /**
     * `400 photo_required`: the scanned disc's release has no format yet, and naming one needs
     * photos of the case. The add sheet then shows the format menu and the photos.
     */
    data object FormatNeedsPhotos : LibraryAddError("photo_required") {
        override val userMessage
            get() = "Nobody has named this disc’s format yet. Add photos of the case’s front and back to name it, or choose Not sure."
    }

    /**
     * `422 barcode_not_on_file`: the scanned barcode's release is gone. The disc form opens for
     * it, with this as its banner (agreed with iOS CLI-33).
     */
    data object BarcodeNotOnFile : LibraryAddError("barcode_not_on_file") {
        override val userMessage get() = "This barcode isn’t in our catalog any more. Tell us about the disc to add it."
    }

    /**
     * `422 release_not_for_title`: the release picked from the list has moved to another title
     * since it was read. The list is read again, with this above it.
     */
    data object ReleaseNotForTitle : LibraryAddError("release_not_for_title") {
        override val userMessage get() = "That release has moved to another title. Choose again from the list as it is now."
    }
}

/** Why a copy's change (EP-040, EP-041, EP-041b, EP-042) was refused, in the app's words. */
sealed class LibraryUpdateError(detail: String) : Exception(detail), UserFacingError {
    /** `400 scanned_copy_locked`: a scanned copy's format is its barcode's (DEC-33). Same words as iOS. */
    data object ScannedCopyLocked : LibraryUpdateError("scanned_copy_locked") {
        override val userMessage
            get() = "This copy was added by scanning its barcode, so its format is the barcode’s and can’t be changed here."
    }

    /**
     * `409 copy_no_longer_owned` (LIB-14): another device removed the copy, which is read-only
     * until restored. The store drops it from the library (iOS CLI-34's words).
     */
    data object CopyNoLongerOwned : LibraryUpdateError(COPY_NO_LONGER_OWNED) {
        override val userMessage get() = "This copy was removed on another device."
    }

    /** EP-041b `400 all_formats_missing`: a copy with nothing left is removed, not flagged. */
    data object AllFormatsMissing : LibraryUpdateError("all_formats_missing") {
        override val userMessage get() = "Every disc can’t be missing. If nothing is left in the case, remove the copy instead."
    }

    /** EP-041b `400 format_not_in_case`: the case changed since the sheet opened. */
    data object FormatNotInCase : LibraryUpdateError("format_not_in_case") {
        override val userMessage get() = "This copy’s case has changed. Close this and open it again."
    }
}

/** Why a restore (EP-040a) was refused. */
sealed class LibraryRestoreError(detail: String) : Exception(detail), UserFacingError {
    /** `409 copy_still_owned`: another device already restored the copy. */
    data object AlreadyRestored : LibraryRestoreError("copy_still_owned") {
        override val userMessage get() = "This copy is already back in your library."
    }
}

/** One page of EP-040b, and whether there is another. */
data class PreviouslyOwnedPage(val titles: List<PreviouslyOwnedTitle>, val page: Int, val hasMore: Boolean)

private const val COPY_NO_LONGER_OWNED = "copy_no_longer_owned"

/** A by-copy change's `409 copy_no_longer_owned` as [LibraryUpdateError.CopyNoLongerOwned]. */
private fun copyGone(e: ApiError.Http): Throwable? =
    if (e.status == 409 && e.serverCode == COPY_NO_LONGER_OWNED) LibraryUpdateError.CopyNoLongerOwned else null

/**
 * The user's library, flattened to one item per unit. [fetchLibrary] reads all of it; a change
 * answers only the title it touched (DEC-40), as a [LibraryTitleChange] to apply to the library
 * the app holds.
 */
@Singleton
class LibraryService @Inject constructor(
    private val api: LibraryApi,
    private val genres: GenreTranslator,
) {

    /**
     * Reads every page. iOS reads only the first, which truncates a library of more than 20
     * titles (ios-gaps.md G16). A title that moves between pages mid-read is kept once.
     */
    suspend fun fetchLibrary(): List<LibraryItemImpl> {
        val titles = ArrayList<InventoryTitleDTO>()
        var page = 1
        do {
            val response = api.fetchLibrary(page, PAGE_SIZE)
            titles += response.items
            val more = response.items.isNotEmpty() && page < response.totalPages
            page++
        } while (more && page <= MAX_PAGES)
        return titles.distinctBy { it.mediaItemId }.flatten()
    }

    /**
     * Every copy of one title the user owns now, read from the server (CLI-59), as the change of
     * putting them in place of the ones the app holds. The server counts the read as the title's
     * view from the library, so it is for the library's title screen alone. A title with no copy
     * left answers 404, which is the change of dropping it. [source] is the screen's
     * `X-Flyk-Source`.
     */
    suspend fun fetchTitle(titleId: String, source: String = FlykSource.LIBRARY_DETAIL): LibraryTitleChange =
        try {
            LibraryTitleChange(titleId, api.fetchTitle(titleId, source).toLibraryItems(genres))
        } catch (e: ApiError.Http) {
            if (e.status == 404 && e.serverCode == NOT_OWNED) LibraryTitleChange(titleId, emptyList()) else throw e
        }

    /**
     * For a series, [ownedSeasons] or [selectAllSeasons] choose the seasons; a movie sends
     * neither (`selectAllSeasons` on a movie is `400 invalid_seasons`, CLI-74). [alsoIncludes]
     * is the answer to "Anything else in the case?" (LIB-11); null leaves it out. [upc] is a
     * scan's barcode, [mediaReleaseId] a release picked from the title's list (DEC-26). [photos]
     * of the case go with a scan's add that names its release's format (DEC-45 (7)), as
     * multipart.
     */
    suspend fun addMediaItem(
        flyksId: String,
        format: MediaFormat,
        condition: ItemCondition,
        ownedSeasons: List<Int>? = null,
        selectAllSeasons: Boolean = false,
        alsoIncludes: List<MediaFormat>? = null,
        upc: String? = null,
        mediaReleaseId: String? = null,
        photos: SubmissionPhotos? = null,
    ): LibraryTitleChange {
        val payload = AddMediaItemToLibraryPayload(
            mediaItemFlyksID = flyksId,
            format = format.raw,
            condition = condition.raw,
            ownedSeasons = ownedSeasons,
            selectAllSeasons = selectAllSeasons,
            upc = upc,
            mediaReleaseId = mediaReleaseId,
            alsoIncludes = alsoIncludes?.map { it.raw },
        )
        return mapHttpErrors({ addError(it, sentPhotos = photos != null) }) {
            if (photos != null) api.addItemWithPhotos(payload, photos.parts()) else api.addItem(payload)
        }.toTitleChange(genres)
    }

    /**
     * EP-039's refusals the app words itself; null leaves the server's. The photo ones only when
     * photos were sent: a plain add's 503 is the server's capacity answer, not the photo work's.
     */
    private fun addError(e: ApiError.Http, sentPhotos: Boolean): Throwable? =
        when {
            e.status == 400 && e.serverCode == "photo_required" -> LibraryAddError.FormatNeedsPhotos
            e.status == 422 && e.serverCode == "barcode_not_on_file" -> LibraryAddError.BarcodeNotOnFile
            e.status == 422 && e.serverCode == "release_not_for_title" -> LibraryAddError.ReleaseNotForTitle
            !sentPhotos -> null
            e.status == 413 -> BarcodeServiceError.PhotosTooLarge
            e.status == 503 -> BarcodeServiceError.ServerBusy
            e.status == 400 -> when (val code = e.serverCode) {
                "photo_unsupported_type", "photo_dimensions_invalid", "photo_unreadable" -> BarcodeServiceError.PhotoRejected(code)
                else -> null
            }
            else -> null
        }

    /**
     * [inventoryItemId] is [LibraryItemImpl.id] (per unit), not the title id. The copy is kept as
     * no longer owned (LIB-14), with [reason] when the owner gave one; null leaves it out. A copy
     * already removed is [LibraryUpdateError.CopyNoLongerOwned].
     */
    suspend fun removeItem(inventoryItemId: String, reason: NoLongerOwnedReason? = null): LibraryTitleChange =
        mapHttpErrors(::copyGone) {
            api.removeItem(RemoveMediaItemPayload(inventoryItemId, reason?.raw)).toTitleChange(genres)
        }

    /**
     * One page of the copies that left the library (EP-040b), [PAGE_SIZE] titles a page, 1-based.
     * A page past the last is empty.
     */
    suspend fun fetchPreviouslyOwned(page: Int): PreviouslyOwnedPage {
        val response = api.fetchPreviouslyOwned(page, PAGE_SIZE)
        return PreviouslyOwnedPage(
            titles = response.items.filter { it.copies.isNotEmpty() }.map { it.toPreviouslyOwned(genres) },
            page = page,
            hasMore = response.items.isNotEmpty() && response.hasMore,
        )
    }

    /**
     * Brings a removed copy back (EP-040a): the title it belongs to, with the copy among its owned
     * ones. One another device restored first is [LibraryRestoreError.AlreadyRestored].
     */
    suspend fun restoreItem(inventoryItemId: String): LibraryTitleChange =
        mapHttpErrors({ if (it.status == 409 && it.serverCode == "copy_still_owned") LibraryRestoreError.AlreadyRestored else null }) {
            api.restoreItem(RestoreInventoryItemPayload(inventoryItemId)).toTitleChange(genres)
        }

    /**
     * The discs gone from one copy's case (EP-041b), the whole set in tier order; empty clears it.
     */
    suspend fun updateMissingFormats(inventoryItemId: String, missing: List<MediaFormat>): LibraryTitleChange =
        mapHttpErrors({ e ->
            copyGone(e) ?: when {
                e.status == 400 && e.serverCode == "all_formats_missing" -> LibraryUpdateError.AllFormatsMissing
                e.status == 400 && e.serverCode == "format_not_in_case" -> LibraryUpdateError.FormatNotInCase
                else -> null
            }
        }) {
            api.updateMissing(UpdateMissingFormatsPayload(inventoryItemId, missing.map { it.raw })).toTitleChange(genres)
        }

    /**
     * [formatRaw] is the format as sent: a scanned copy's is sent back as the server gave it,
     * since its format can't change and may be one the app has no case for (CLI-57).
     * [alsoIncludes] is the case's other formats (LIB-11): null leaves the copy's as they are,
     * and a scanned copy always sends null.
     */
    suspend fun updateItem(
        inventoryItemId: String,
        format: MediaFormat,
        condition: ItemCondition,
        formatRaw: String = format.raw,
        alsoIncludes: List<MediaFormat>? = null,
    ): LibraryTitleChange =
        mapHttpErrors({ if (it.status == 400 && it.serverCode == SCANNED_COPY_LOCKED) LibraryUpdateError.ScannedCopyLocked else copyGone(it) }) {
            api.updateItem(UpdateInventoryItemPayload(inventoryItemId, formatRaw, condition.raw, alsoIncludes?.map { it.raw }))
                .toTitleChange(genres)
        }

    /**
     * Never pass an empty [ownedSeasons] (400): remove the unit instead, or pass
     * [selectAllSeasons] = true to restore whole-series ownership.
     */
    suspend fun updateOwnedSeasons(
        inventoryItemId: String,
        ownedSeasons: List<Int>?,
        selectAllSeasons: Boolean,
    ): LibraryTitleChange {
        require(ownedSeasons == null || ownedSeasons.isNotEmpty()) {
            "Empty ownedSeasons is rejected by the server; remove the item or select all seasons"
        }
        return mapHttpErrors(::copyGone) {
            api.updateSeasons(UpdateOwnedSeasonsPayload(inventoryItemId, ownedSeasons, selectAllSeasons))
                .toTitleChange(genres)
        }
    }

    private fun List<InventoryTitleDTO>.flatten(): List<LibraryItemImpl> = flatMap { it.toLibraryItems(genres) }

    private companion object {
        /** EP-041's refusal of a different format on a scanned copy (LIB-10, DEC-33). */
        const val SCANNED_COPY_LOCKED = "scanned_copy_locked"

        /** The single-title read's 404 code: the user owns no copy of the title. */
        const val NOT_OWNED = "not_found"

        /** The most the server returns per page. */
        const val PAGE_SIZE = 100

        /** Stops a server that never reports a last page from looping forever. */
        const val MAX_PAGES = 200
    }
}
