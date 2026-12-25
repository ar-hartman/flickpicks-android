package com.flykpicks.android.ui.screens.search

import com.flykpicks.android.api.endpoints.BarcodeDisputeRequest
import com.flykpicks.android.model.BarcodeDisputeDTO
import com.flykpicks.android.model.EditionDTO
import com.flykpicks.android.model.enums.MediaFormat
import java.util.Locale

/**
 * The release a dispute is about, as the form opens on it (DEC-32, CLI-60). A dispute is sent
 * as the fields that differ from these values.
 *
 * Filled from the scan's answer (EP-029a), or from a library copy and its release on EP-030b.
 * A value the app couldn't learn is null, and the form starts that field blank and sends it only
 * once the user types in it.
 */
data class DisputedRelease(
    /** What EP-029d is sent as `upc`: the raw scanner string, a report's `upc`, or EP-030b's. */
    val upc: String,
    /**
     * The release's title. Null when it isn't known: a copy that the user's own title dispute
     * moved under another title.
     */
    val title: String?,
    val mediaType: SubmissionMediaType,
    /** The release title's year, only as the Year field's placeholder. Null when unknown. */
    val year: String?,
    /** Null for a release whose format is `UNKNOWN`: nobody has named one yet. */
    val format: MediaFormat?,
    /** The case's other formats (LIB-11). */
    val alsoIncludes: Set<MediaFormat> = emptySet(),
    val edition: EditionDTO? = null,
    /** The seasons the release holds, from EP-030b. Null when they couldn't be read. */
    val seasons: List<Int>? = null,
)

/** Every field of the dispute form, as the user has it now. */
data class DisputeFields(
    val title: String = "",
    val mediaType: SubmissionMediaType = SubmissionMediaType.MOVIE,
    /** Digits only. A hint, sent only with a changed title. */
    val year: String = "",
    /** Null until a format is chosen on a release whose format is `UNKNOWN`. */
    val format: MediaFormat? = null,
    val alsoIncludes: Set<MediaFormat> = emptySet(),
    val editionName: String = "",
    val editionTags: Set<String> = emptySet(),
    val studioLabel: String = "",
    /** At most [BarcodeDisputeForm.MAX_REGION_CODE] characters. */
    val regionCode: String = "",
    /** Digits only. Blank isn't sent: the server takes only 1 to 999. */
    val discCount: String = "",
    val outOfPrint: Boolean = false,
    /** Numbers and ranges, e.g. "1, 2" or "1-3". Shown only for a series. */
    val seasons: String = "",
)

/**
 * The dispute form (iOS CLI-31's design, agreed 2026-12-24): the release's values, overlaid by
 * the user's open report when they change it, and what they have changed since.
 *
 * [fields] start equal to [start]. Send is offered once they differ and are valid. What is sent
 * is every field that differs from the [release], not from [start]: filing again replaces the
 * whole report, so a field the report already changed is sent again.
 */
data class BarcodeDisputeForm(
    val release: DisputedRelease,
    /** The user's open report of this barcode, when they are changing it. */
    val report: BarcodeDisputeDTO? = null,
    val start: DisputeFields,
    val fields: DisputeFields = start,
) {
    /** Blank, or 1 to 999. */
    val isDiscCountValid: Boolean
        get() = fields.discCount.isEmpty() || fields.discCount.toIntOrNull() in 1..UnknownTitleForm.MAX_DISC_COUNT

    /** The seasons typed, or null when they can't be read. Empty for a blank field. */
    val parsedSeasons: List<Int>? get() = parseSeasons(fields.seasons)

    val isSeasonsValid: Boolean get() = !showsSeasons || parsedSeasons != null

    /** Seasons are asked for only while the type is a series. */
    val showsSeasons: Boolean get() = fields.mediaType == SubmissionMediaType.TV

    /** "Also in the case" waits for a main format. */
    val canPickAlsoIncludes: Boolean get() = fields.format != null

    val hasChanges: Boolean get() = fields != start

    /**
     * Send waits for a valid form that would send something. An edit the server keeps
     * anyway (a blank Discs, a title typed back to the release's) leaves it off, as on iOS.
     */
    val canSend: Boolean get() = hasChanges && isDiscCountValid && isSeasonsValid && request() != null

    fun edit(change: (DisputeFields) -> DisputeFields): BarcodeDisputeForm {
        val next = change(fields)
        // The case's other formats never include its main one.
        val format = next.format
        return copy(fields = if (format != null && format in next.alsoIncludes) next.copy(alsoIncludes = next.alsoIncludes - format) else next)
    }

    /**
     * EP-029d's body: the fields that differ from the release. Null when nothing does, so
     * nothing is sent (the server would answer `422 no_change`).
     */
    fun request(): BarcodeDisputeRequest? {
        val f = fields
        var any = false
        fun <T> changed(value: T?): T? = value?.also { any = true }

        // The title, by the agreed rule: the open report's title again keeps it by id, at no
        // search; the release's own title isn't a change; any other text is matched in words.
        val typed = fold(f.title)
        val reportedId = report?.proposed?.mediaItemFlyksID.takeIf { report?.fields?.contains(FIELD_TITLE) == true }
        val reportedTitle = report?.proposed?.title.takeIf { reportedId != null }
        var titleId: String? = null
        var titleWords: String? = null
        when {
            typed.isEmpty() -> Unit
            reportedId != null && reportedTitle != null && typed == fold(reportedTitle) -> titleId = changed(reportedId)
            release.title != null && typed == fold(release.title) -> Unit
            else -> titleWords = changed(collapsed(f.title))
        }

        val formatChanged = f.format != null && (f.format != release.format || f.alsoIncludes != release.alsoIncludes)
        val edition = release.edition
        val name = collapsed(f.editionName).takeIf { it != edition?.editionName.orEmpty().let(::collapsed) }
        val tags = f.editionTags.takeIf { it != edition?.editionTags.orEmpty().toSet() }
        val label = collapsed(f.studioLabel).takeIf { it != edition?.studioLabel.orEmpty().let(::collapsed) }
        val region = f.regionCode.trim().takeIf { it != edition?.regionCode.orEmpty().trim() }
        val discs = f.discCount.toIntOrNull()?.takeIf { it != edition?.discCount }
        val outOfPrint = f.outOfPrint.takeIf { it != (edition?.outOfPrint ?: false) }
        val seasons = if (showsSeasons) {
            val typedSeasons = parsedSeasons
            val known = release.seasons
            when {
                typedSeasons == null -> null
                known == null -> typedSeasons.takeIf { it.isNotEmpty() }
                else -> typedSeasons.takeIf { it != known.distinct().sorted() }
            }
        } else {
            null
        }

        val request = BarcodeDisputeRequest(
            upc = release.upc,
            mediaItemFlyksID = titleId,
            title = titleWords,
            mediaType = titleWords?.let { f.mediaType.raw },
            year = titleWords?.let { f.year.toIntOrNull() },
            format = changed(f.format?.raw.takeIf { formatChanged }),
            alsoIncludes = if (formatChanged) inTierOrder(f.alsoIncludes).map { it.raw } else null,
            editionName = changed(name),
            editionTags = changed(tags?.toList()),
            studioLabel = changed(label),
            regionCode = changed(region),
            discCount = changed(discs),
            seasons = changed(seasons),
            outOfPrint = changed(outOfPrint),
        )
        return request.takeIf { any }
    }

    companion object {
        const val MAX_REGION_CODE = 16
        const val MAX_SEASON = 200
        const val FIELD_TITLE = "TITLE"

        /**
         * The form for [release]. With [report], the user's open report of it, the fields it
         * changed start as it proposed them.
         */
        fun open(release: DisputedRelease, report: BarcodeDisputeDTO? = null): BarcodeDisputeForm {
            val edition = release.edition
            var start = DisputeFields(
                title = release.title.orEmpty(),
                mediaType = release.mediaType,
                // "Not sure" is never proposed: it starts as "Choose", as on iOS (CLI-57).
                format = release.format?.takeIf { it.isKnown },
                alsoIncludes = release.alsoIncludes.filterTo(LinkedHashSet()) { it.isKnown },
                editionName = edition?.editionName.orEmpty(),
                editionTags = edition?.editionTags.orEmpty().toCollection(LinkedHashSet()),
                studioLabel = edition?.studioLabel.orEmpty(),
                regionCode = edition?.regionCode.orEmpty(),
                discCount = edition?.discCount?.toString().orEmpty(),
                outOfPrint = edition?.outOfPrint ?: false,
                seasons = release.seasons?.let(::seasonsText).orEmpty(),
            )
            val proposed = report?.proposed
            if (proposed != null) {
                for (field in report.fields) {
                    start = when (field) {
                        FIELD_TITLE -> start.copy(
                            title = proposed.title ?: start.title,
                            mediaType = SubmissionMediaType.entries.firstOrNull { it.raw == proposed.mediaType } ?: start.mediaType,
                        )
                        "FORMAT" -> start.copy(
                            format = MediaFormat.fromRaw(proposed.format)?.takeIf { it.isKnown } ?: start.format,
                            alsoIncludes = proposed.alsoIncludes?.mapNotNullTo(LinkedHashSet(), MediaFormat::fromRaw) ?: start.alsoIncludes,
                        )
                        "EDITION_NAME" -> start.copy(editionName = proposed.editionName.orEmpty())
                        "EDITION_TAGS" -> start.copy(editionTags = proposed.editionTags.orEmpty().toCollection(LinkedHashSet()))
                        "STUDIO_LABEL" -> start.copy(studioLabel = proposed.studioLabel.orEmpty())
                        "REGION_CODE" -> start.copy(regionCode = proposed.regionCode.orEmpty())
                        "DISC_COUNT" -> start.copy(discCount = proposed.discCount?.toString() ?: start.discCount)
                        "SEASONS" -> start.copy(seasons = proposed.seasons?.let(::seasonsText).orEmpty())
                        "OUT_OF_PRINT" -> start.copy(outOfPrint = proposed.outOfPrint ?: start.outOfPrint)
                        else -> start
                    }
                }
            }
            return BarcodeDisputeForm(release, report, start)
        }
    }
}

/** Seasons as the field shows them: "1, 2, 3". */
fun seasonsText(seasons: List<Int>): String = seasons.distinct().sorted().joinToString(", ")

/**
 * The seasons in [text]: numbers from 0 to 200 separated by commas or spaces, and ranges with
 * "-" or "–" ("1-3"). Ascending, without repeats; empty for a blank field. Null when any part
 * can't be read, or a range runs backwards.
 */
fun parseSeasons(text: String): List<Int>? {
    val seasons = sortedSetOf<Int>()
    // "1 - 3" is a range too, so a dash takes the numbers either side of it.
    val normalized = text.replace('–', '-').replace(Regex("\\s*-\\s*"), "-")
    for (part in normalized.split(Regex("[,\\s]+")).filter { it.isNotEmpty() }) {
        val numbers = part.split('-').map { it.toIntOrNull()?.takeIf { n -> n in 0..BarcodeDisputeForm.MAX_SEASON } ?: return null }
        when (numbers.size) {
            1 -> seasons += numbers[0]
            2 -> if (numbers[0] <= numbers[1]) seasons += numbers[0]..numbers[1] else return null
            else -> return null
        }
    }
    return seasons.toList()
}

/** The case's formats as one line, main first: "4K UHD + Blu-Ray". */
fun caseFormatsText(main: String, alsoIncludes: Collection<MediaFormat>): String =
    (listOf(main) + inTierOrder(alsoIncludes).map { it.displayName }).joinToString(" + ")

/** 4K, Blu-ray, DVD, VHS, digital: the server's tier order. "Not sure", in no case's list, sorts last. */
fun inTierOrder(formats: Collection<MediaFormat>): List<MediaFormat> =
    formats.sortedBy { TIER_ORDER.indexOf(it).takeIf { tier -> tier >= 0 } ?: TIER_ORDER.size }

private val TIER_ORDER = listOf(MediaFormat.UHD_4K, MediaFormat.BLURAY, MediaFormat.DVD, MediaFormat.VHS, MediaFormat.DIGITAL)

/** Trimmed, runs of space one space. */
private fun collapsed(text: String) = text.trim().replace(Regex("\\s+"), " ")

/** The server's title fold: trimmed, spaces collapsed, lowercased. */
private fun fold(text: String) = collapsed(text).lowercase(Locale.ROOT)
