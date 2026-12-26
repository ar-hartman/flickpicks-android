package com.flykpicks.android.model

import com.flykpicks.android.model.enums.ItemCondition
import com.flykpicks.android.model.enums.MediaFormat
import com.flykpicks.android.model.enums.MediaType
import com.flykpicks.android.model.enums.NoLongerOwnedReason
import com.flykpicks.android.util.GenreTranslator

/**
 * One physical copy in the user's library.
 * [id] is the `mediaInventoryItemId` — the per-unit key every mutation endpoint takes.
 * [titleId] is the `mediaItemId` — the catalog key used for grouping and search linkage.
 */
data class LibraryItemImpl(
    val id: String,
    val titleId: String,
    val title: String,
    val mediaType: MediaType,
    /** 0 when unknown. */
    val year: Int,
    val genre: String,
    val posterUrl: String?,
    /** The detail screen's backdrop (CLI-24); null when the provider has none. */
    val backdropUrl: String? = null,
    /** Owned season numbers joined with ", "; null for movies and whole-series TV. */
    val season: String?,
    /** TV only; null means the unit owns the whole series. */
    val ownedSeasons: List<Int>?,
    val format: MediaFormat,
    val condition: ItemCondition,
    val appraisalValue: Double,
    val appraisalSource: String,
    val dateAdded: String?,
    val overview: String,
    /**
     * Added by scanning its barcode (`addedVia` `SCAN`, DEC-33): its format and edition are its
     * release's, so EP-041 refuses a different format (`scanned_copy_locked`). The edit sheet
     * shows the format read-only, with a link to dispute it (CLI-60).
     */
    val isScanned: Boolean = false,
    /** The release the copy is linked to: its scanned barcode's, or one picked from the title's list. */
    val mediaReleaseId: String? = null,
    /** The user's own open dispute of the copy's release, shown as under review (LIB-09). */
    val openDispute: BarcodeDisputeDTO? = null,
    /**
     * [format] as the server sent it. They differ only for a token this build doesn't know,
     * which [format] reads as `UNKNOWN`. A scanned copy's format can't change, so an edit sends
     * this back as it came.
     */
    val formatRaw: String = format.raw,
    /** The case's other formats, in tier order (LIB-11). */
    val alsoIncludes: List<MediaFormat> = emptyList(),
    /** The release's edition; on a scanned copy it is the copy's (LIB-10). */
    val releaseEdition: EditionDTO? = null,
    /**
     * The discs the owner flagged gone from the case (LIB-14, DEC-34), in tier order: a subset of
     * [format] and [alsoIncludes], never all of them. Shown as [missingLine].
     */
    val missingFormats: List<MediaFormat> = emptyList(),
) {
    /** "DVD missing", or null when nothing is (CLI-34's words). */
    val missingLine: String? get() = missingLine(missingFormats)
    /** Always true for movies, whose units carry no seasons. */
    fun ownsSeason(seasonNumber: Int): Boolean = ownedSeasons == null || seasonNumber in ownedSeasons

    /** The server's `DEFAULT` source is a flat placeholder, not a valuation. */
    val isAppraised: Boolean get() = appraisalSource != UNAPPRAISED_SOURCE

    companion object {
        const val UNAPPRAISED_SOURCE = "DEFAULT"
    }
}

/**
 * The discs gone from a case as one line, in the order given (the server's tier order), as iOS
 * words it (CLI-34): "DVD missing", "DVD and Digital missing", "Blu-Ray, DVD and Digital
 * missing". Null for none.
 */
fun missingLine(formats: List<MediaFormat>): String? {
    val names = formats.map { it.displayName }
    val joined = when (names.size) {
        0 -> return null
        1 -> names[0]
        else -> names.dropLast(1).joinToString(", ") + " and " + names.last()
    }
    return "$joined missing"
}

/** `CopyAddedVia` for a copy added with a scanned barcode (LIB-10). */
private const val ADDED_VIA_SCAN = "SCAN"

/** Flattens title → copies → units into one item per physical unit (blueprint Appendix A). */
fun InventoryTitleDTO.toLibraryItems(genres: GenreTranslator): List<LibraryItemImpl> =
    copies.flatMap { copy ->
        copy.units.map { unit ->
            // The server sends null or an empty list for "whole series"; iOS keeps the empty
            // list and then reads it as owning no seasons (ios-gaps.md G24).
            val seasons = if (isMovie) null else unit.ownedSeasons?.takeIf { it.isNotEmpty() }
            LibraryItemImpl(
                id = unit.mediaInventoryItemId,
                titleId = mediaItemId,
                title = displayTitle,
                mediaType = if (isMovie) MediaType.FILM else MediaType.TV,
                year = releaseYear,
                genre = genres.joinedNames(genreIds),
                posterUrl = posterUrl,
                backdropUrl = backdropUrl,
                season = seasons?.joinToString(", "),
                ownedSeasons = seasons,
                // A format the app has no case for is "Not sure", not a format nobody named (CLI-57).
                format = MediaFormat.fromRaw(copy.format) ?: MediaFormat.UNKNOWN,
                // A condition the app has no case for is "Not sure", as the server reads one (DEC-44, CLI-58).
                condition = ItemCondition.fromRaw(copy.condition) ?: ItemCondition.UNKNOWN,
                appraisalValue = copy.appraisalValue,
                appraisalSource = copy.appraisalSource,
                dateAdded = unit.dateAdded,
                overview = overview.orEmpty(),
                isScanned = copy.addedVia == ADDED_VIA_SCAN,
                mediaReleaseId = copy.mediaReleaseId,
                openDispute = copy.openDispute,
                formatRaw = copy.format,
                alsoIncludes = copy.alsoIncludes.mapNotNull(MediaFormat::fromRaw),
                releaseEdition = copy.releaseEdition,
                missingFormats = copy.missingFormats.mapNotNull(MediaFormat::fromRaw).filter { it.isKnown },
            )
        }
    }

/**
 * What one inventory change did to the library (DEC-40): every copy of [titleId] is now [items],
 * which is empty when the change took the title's last copy. Nothing else in the library changed,
 * so a change made on another device arrives with the next load, not with this.
 */
data class LibraryTitleChange(val titleId: String, val items: List<LibraryItemImpl>) {
    /**
     * [library] with this title's copies replaced by [items]. They take the place of the title's
     * first copy, and a title new to [library] goes at the end, which is where the server lists
     * a title whose first copy was just added.
     */
    fun applyTo(library: List<LibraryItemImpl>): List<LibraryItemImpl> {
        val at = library.indexOfFirst { it.titleId == titleId }
        val others = library.filterNot { it.titleId == titleId }
        // Everything before the title's first copy is another title's, so `at` indexes `others` too.
        return if (at < 0) others + items else others.take(at) + items + others.drop(at)
    }
}

/** Flattens a mutation's answer into the change it made. */
fun InventoryMutationResponse.toTitleChange(genres: GenreTranslator): LibraryTitleChange =
    LibraryTitleChange(mediaItemId, title?.toLibraryItems(genres).orEmpty())

/**
 * A copy that left the library (LIB-14, DEC-39), as EP-040b lists it: read-only but for restore.
 * [item]'s [LibraryItemImpl.id] is what EP-040a takes.
 */
data class PreviouslyOwnedCopy(
    val item: LibraryItemImpl,
    /** When it was removed, ISO-8601. */
    val noLongerOwnedAt: String?,
    /** Null when the owner gave none, or gave one this build doesn't know. */
    val reason: NoLongerOwnedReason?,
)

/** One title on the Previously Owned screen, with the copies of it that left the library. Never empty. */
data class PreviouslyOwnedTitle(val titleId: String, val copies: List<PreviouslyOwnedCopy>) {
    val title: String get() = copies.first().item.title
    val year: Int get() = copies.first().item.year
    val posterUrl: String? get() = copies.first().item.posterUrl
}

/** EP-040b's title, its copies in the server's order. */
fun InventoryTitleDTO.toPreviouslyOwned(genres: GenreTranslator): PreviouslyOwnedTitle {
    val units = copies.flatMap { it.units }
    val items = toLibraryItems(genres)
    return PreviouslyOwnedTitle(
        titleId = mediaItemId,
        copies = items.zip(units) { item, unit ->
            PreviouslyOwnedCopy(item, unit.noLongerOwnedAt, NoLongerOwnedReason.fromRaw(unit.noLongerOwnedReason))
        },
    )
}
