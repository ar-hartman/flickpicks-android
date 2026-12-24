package com.flykpicks.android.service

import com.flykpicks.android.api.ApiError
import com.flykpicks.android.api.endpoints.AddMediaItemToLibraryPayload
import com.flykpicks.android.api.endpoints.FlykSource
import com.flykpicks.android.api.endpoints.LibraryApi
import com.flykpicks.android.api.endpoints.RemoveMediaItemPayload
import com.flykpicks.android.api.endpoints.UpdateInventoryItemPayload
import com.flykpicks.android.api.endpoints.UpdateOwnedSeasonsPayload
import com.flykpicks.android.model.InventoryTitleDTO
import com.flykpicks.android.model.LibraryItemImpl
import com.flykpicks.android.model.LibraryTitleChange
import com.flykpicks.android.model.enums.ItemCondition
import com.flykpicks.android.model.enums.MediaFormat
import com.flykpicks.android.model.toLibraryItems
import com.flykpicks.android.model.toTitleChange
import com.flykpicks.android.util.GenreTranslator
import javax.inject.Inject
import javax.inject.Singleton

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

    /** For TV, [ownedSeasons] + [selectAllSeasons] choose the seasons; ignored for movies. */
    suspend fun addMediaItem(
        flyksId: String,
        format: MediaFormat,
        condition: ItemCondition,
        ownedSeasons: List<Int>? = null,
        selectAllSeasons: Boolean = true,
    ): LibraryTitleChange = api.addItem(
        AddMediaItemToLibraryPayload(flyksId, format.raw, condition.raw, ownedSeasons, selectAllSeasons),
    ).toTitleChange(genres)

    /** [inventoryItemId] is [LibraryItemImpl.id] (per unit), not the title id. */
    suspend fun removeItem(inventoryItemId: String): LibraryTitleChange =
        api.removeItem(RemoveMediaItemPayload(inventoryItemId)).toTitleChange(genres)

    suspend fun updateItem(
        inventoryItemId: String,
        format: MediaFormat,
        condition: ItemCondition,
    ): LibraryTitleChange =
        api.updateItem(UpdateInventoryItemPayload(inventoryItemId, format.raw, condition.raw)).toTitleChange(genres)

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
        return api.updateSeasons(UpdateOwnedSeasonsPayload(inventoryItemId, ownedSeasons, selectAllSeasons))
            .toTitleChange(genres)
    }

    private fun List<InventoryTitleDTO>.flatten(): List<LibraryItemImpl> = flatMap { it.toLibraryItems(genres) }

    private companion object {
        /** The single-title read's 404 code: the user owns no copy of the title. */
        const val NOT_OWNED = "not_found"

        /** The most the server returns per page. */
        const val PAGE_SIZE = 100

        /** Stops a server that never reports a last page from looping forever. */
        const val MAX_PAGES = 200
    }
}
