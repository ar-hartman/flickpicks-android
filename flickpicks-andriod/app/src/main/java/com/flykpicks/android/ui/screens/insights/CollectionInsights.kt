package com.flykpicks.android.ui.screens.insights

import com.flykpicks.android.model.LibraryItemImpl
import com.flykpicks.android.model.enums.ItemCondition
import com.flykpicks.android.model.enums.MediaFormat
import com.flykpicks.android.util.primaryGenre

/** A copy worth showing among the most valuable: one row per title, format and condition. */
data class ValuableCopy(
    val titleId: String,
    val title: String,
    val posterUrl: String?,
    val format: MediaFormat,
    val condition: ItemCondition,
    val value: Double,
)

/**
 * The library summed up (iOS `CollectionInsightsView`). The backend has no insights endpoint, so
 * this is worked out from the library on the device, as the iOS repo's own reconciliation notes
 * prefer (EXP-009); it counts what the Library tab shows. Every count is of physical items.
 */
data class CollectionInsights(
    val totalItems: Int,
    /** The sum of real appraisals; null when no item has one. */
    val totalValue: Double?,
    val appraisedItems: Int,
    /** Most first. */
    val formats: List<Pair<MediaFormat, Int>>,
    /** By each title's first genre, as the Library tab groups them; most first, at most [GENRE_LIMIT]. */
    val genres: List<Pair<String, Int>>,
    /** In place of iOS's "Rarest Items": the server keeps no rarity, only appraisals. At most [VALUABLE_LIMIT]. */
    val mostValuable: List<ValuableCopy>,
) {
    companion object {
        /** iOS shows the first eight genres. */
        const val GENRE_LIMIT = 8
        const val VALUABLE_LIMIT = 5
    }
}

fun collectionInsights(items: List<LibraryItemImpl>): CollectionInsights {
    val appraised = items.filter { it.isAppraised }
    return CollectionInsights(
        totalItems = items.size,
        totalValue = appraised.takeIf { it.isNotEmpty() }?.sumOf { it.appraisalValue },
        appraisedItems = appraised.size,
        formats = items.groupingBy { it.format }.eachCount().entries
            .sortedWith(compareByDescending<Map.Entry<MediaFormat, Int>> { it.value }.thenBy { it.key.ordinal })
            .map { it.key to it.value },
        genres = items.groupingBy { genreOf(it) }.eachCount().entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.key })
            .take(CollectionInsights.GENRE_LIMIT)
            .map { it.key to it.value },
        mostValuable = appraised
            .distinctBy { Triple(it.titleId, it.format, it.condition) }
            .sortedWith(compareByDescending<LibraryItemImpl> { it.appraisalValue }.thenBy { it.title })
            .take(CollectionInsights.VALUABLE_LIMIT)
            .map { ValuableCopy(it.titleId, it.title, it.posterUrl, it.format, it.condition, it.appraisalValue) },
    )
}

// The genre lookup names an id it doesn't know "—".
private fun genreOf(item: LibraryItemImpl): String = primaryGenre(item.genre).takeUnless { it == "—" } ?: "Unknown"
