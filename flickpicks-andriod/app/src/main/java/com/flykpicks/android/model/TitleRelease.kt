package com.flykpicks.android.model

import com.flykpicks.android.model.enums.MediaFormat

/**
 * A scanned barcode on file, carried from the scan to the title's add (iOS `BarcodeScan`, CLI-27,
 * CLI-62). The add sends [upc], so the copy is the release's (`SCAN`). A known [format] and
 * [alsoIncludes] are what the copy gets whatever the add sends, so they're shown read-only.
 * `UNKNOWN` lets the add name the format, with photos of the case (DEC-09, DEC-45 (7)).
 */
data class BarcodeScan(
    val upc: String,
    val format: MediaFormat,
    val alsoIncludes: List<MediaFormat> = emptyList(),
)

/**
 * One release on file for a title (EP-030b's `TitleReleaseDTO`), as the add's release list shows
 * it (DEC-26, LIB-12). [format] is `UNKNOWN` when nobody has named it, or when it's a token this
 * build can't name, so the add asks for the copy's format rather than sending back a guess.
 */
data class TitleRelease(
    val mediaReleaseId: String,
    /** As the case prints it: 12 digits for a UPC-A, 13 for an EAN-13. */
    val upc: String,
    val format: MediaFormat,
    /** The case's other formats, in tier order; empty while [format] is `UNKNOWN`. */
    val alsoIncludes: List<MediaFormat>,
    val edition: EditionDTO?,
    /** The seasons a series' release holds, ascending; empty for a movie and when not known. */
    val seasons: List<Int>,
)

/**
 * Season numbers as the release list words them (agreed with iOS CLI-33): "Season 3" for one,
 * otherwise "Seasons" with every run of two or more in a row as an en-dash range, as in
 * "Seasons 1–2" and "Seasons 1–3, 5".
 */
fun seasonRunsText(seasons: Collection<Int>): String {
    val sorted = seasons.toSortedSet().toList()
    if (sorted.size == 1) return "Season ${sorted.single()}"
    val runs = mutableListOf<String>()
    var start = 0
    for (i in sorted.indices) {
        if (i == sorted.lastIndex || sorted[i + 1] != sorted[i] + 1) {
            runs += if (i == start) "${sorted[i]}" else "${sorted[start]}\u2013${sorted[i]}"
            start = i + 1
        }
    }
    return "Seasons ${runs.joinToString(", ")}"
}
