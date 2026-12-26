package com.flykpicks.android.testing

/** One physical copy of a title, as the inventory endpoints list it. */
data class TestCopy(
    val id: String,
    val format: String = "DVD",
    val condition: String = "GOOD",
    /** Null means the copy owns the whole series. */
    val seasons: List<Int>? = null,
    val appraisalSource: String = "DEFAULT",
    /** `SCAN` for a copy added with a scanned barcode (LIB-10). */
    val addedVia: String = "MANUAL",
    val mediaReleaseId: String? = null,
    /** The caller's open dispute of the copy's release, as JSON (LIB-09). */
    val openDispute: String = "null",
    /** `MediaFormat` tokens, as a JSON array (LIB-11). */
    val alsoIncludes: String = "[]",
    /** The release's `EditionDTO`, as JSON. */
    val releaseEdition: String = "null",
    /** `MediaFormat` tokens flagged gone from the case, as a JSON array (LIB-14). */
    val missingFormats: String = "[]",
    /** EP-040b's removal date, as JSON (LIB-14). */
    val noLongerOwnedAt: String = "null",
    /** EP-040b's reason, as JSON (LIB-14). */
    val noLongerOwnedReason: String = "null",
)

/**
 * An `InventoryTitleDTO`, with every field the server sends since CLI-16 (2026-12-21), including
 * ones the app doesn't read. Genre ids resolve through [GENRES_JSON].
 */
fun inventoryTitleJson(
    titleId: String,
    title: String,
    vararg copies: TestCopy,
    tv: Boolean = false,
    genreIds: String = "[18]",
): String {
    val copiesJson = copies.joinToString(",") { copy ->
        """
        {
          "format": "${copy.format}", "alsoIncludes": ${copy.alsoIncludes}, "missingFormats": ${copy.missingFormats}, "condition": "${copy.condition}",
          "appraisalValue": 12.5, "appraisalSource": "${copy.appraisalSource}",
          "mediaReleaseId": ${copy.mediaReleaseId?.let { "\"$it\"" } ?: "null"},
          "addedVia": "${copy.addedVia}", "openDispute": ${copy.openDispute}, "releaseEdition": ${copy.releaseEdition}, "quantity": 1,
          "units": [{"mediaInventoryItemId": "${copy.id}", "ownedSeasons": ${copy.seasons ?: "null"},
                     "dateAdded": "2026-02-01T00:00:00Z", "editionOverride": null,
                     "noLongerOwnedAt": ${copy.noLongerOwnedAt}, "noLongerOwnedReason": ${copy.noLongerOwnedReason}}]
        }
        """
    }
    return """
    {
      "mediaItemId": "$titleId", "media_type": "${if (tv) "tv" else "movie"}", "overview": "About $title.",
      "posterUrl": "https://cdn.example/posters/$titleId.jpg", "backdropUrl": null,
      "original_language": "en", "genre_ids": $genreIds,
      "popularity": 1.0, "vote_average": 7.5, "vote_count": 10,
      "copies": [$copiesJson],
      "title": ${if (tv) "null" else "\"$title\""}, "original_title": null,
      "release_date": ${if (tv) "null" else "\"1999-10-15\""}, "video": null,
      "name": ${if (tv) "\"$title\"" else "null"}, "original_name": null,
      "first_air_date": ${if (tv) "\"1990-04-08\"" else "null"}, "origin_country": null
    }
    """
}

/** One page of `GET v1/users/inventory/media`. */
fun libraryPageJson(vararg titles: String, page: Int = 1, totalPages: Int = 1): String =
    """{"items":[${titles.joinToString(",")}],"page":$page,"totalPages":$totalPages,"totalItems":${titles.size}}"""

/**
 * What every inventory mutation answers (DEC-40): the one title it changed, or null [title] once
 * the change took the title's last copy.
 */
fun mutationJson(titleId: String, title: String?): String = """{"mediaItemId":"$titleId","title":${title ?: "null"}}"""

/** [mutationJson] for Heat. */
fun heatChangedJson(vararg copies: TestCopy = arrayOf(HEAT_DVD, HEAT_BLURAY)) =
    mutationJson("heat", if (copies.isEmpty()) null else heatJson(*copies))

/** [mutationJson] for Twin Peaks. */
fun twinPeaksChangedJson(vararg copies: TestCopy = arrayOf(PEAKS_BLURAY)) =
    mutationJson("peaks", if (copies.isEmpty()) null else twinPeaksJson(*copies))

const val LIBRARY_PATH = "v1/users/inventory/media"
const val LIBRARY_REMOVE_PATH = "v1/users/inventory/media/remove"
const val LIBRARY_UPDATE_PATH = "v1/users/inventory/media/update"
const val LIBRARY_SEASONS_PATH = "v1/users/inventory/media/seasons"
const val LIBRARY_ADD_PATH = "v1/users/inventory/media/add"
const val LIBRARY_RESTORE_PATH = "v1/users/inventory/media/restore"
const val LIBRARY_MISSING_PATH = "v1/users/inventory/media/missing"
const val PREVIOUSLY_OWNED_PATH = "v1/users/inventory/media/previouslyOwned"

/** One owned title's read, the library's view of it (CLI-59). */
fun libraryTitlePath(titleId: String) = "$LIBRARY_PATH/$titleId"

// A film with two copies and a series with one, used across the library tests.
val HEAT_DVD = TestCopy("heat-dvd", format = "DVD", condition = "GOOD")
val HEAT_BLURAY = TestCopy("heat-bluray", format = "BLURAY", condition = "LIKE_NEW", appraisalSource = "EBAY")
val PEAKS_BLURAY = TestCopy("peaks-bluray", format = "BLURAY", condition = "NEW", seasons = listOf(1, 2))

fun heatJson(vararg copies: TestCopy = arrayOf(HEAT_DVD, HEAT_BLURAY)) =
    inventoryTitleJson("heat", "Heat", *copies, genreIds = "[80, 18]")

fun twinPeaksJson(vararg copies: TestCopy = arrayOf(PEAKS_BLURAY)) =
    inventoryTitleJson("peaks", "Twin Peaks", *copies, tv = true, genreIds = "[9648, 18]")

const val SEASONS_JSON = """
[
  {"seasonNumber": 1, "episodeCount": 8, "airDate": "1990-04-08", "overview": "A body is found.", "voteAverage": 8.3},
  {"seasonNumber": 2, "episodeCount": 22, "airDate": "1990-09-30", "overview": null, "voteAverage": 7.9},
  {"seasonNumber": 3, "episodeCount": 18, "airDate": null, "overview": "", "voteAverage": 0.0}
]
"""
