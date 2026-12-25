package com.flykpicks.android.ui.screens.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.flykpicks.android.model.LibraryItemImpl
import com.flykpicks.android.model.enums.MediaFormat
import com.flykpicks.android.ui.components.sheetCard
import com.flykpicks.android.ui.theme.FlykPicksTheme

/**
 * The answer to "Anything else in the case?" (DEC-34, LIB-11), asked as iOS CLI-32 asks it
 * (agreed 2026-12-24): No | Yes, starting on No. "Yes" offers every other format, and any
 * number of them can be picked. The answer is sent as `alsoIncludes`: the picks for "Yes", `[]`
 * for "No".
 *
 * The question waits for a real main format. A main of null (none picked) or "Not sure" hides
 * it and resets it to No.
 */
@Immutable
data class CaseAnswer(
    /** "Yes": something else is in the case. */
    val hasMore: Boolean = false,
    /** The other formats picked under "Yes". Never the main one. */
    val picked: Set<MediaFormat> = emptySet(),
) {
    /** "Yes" with nothing picked holds Save, with [HOLD_HINT]. */
    val isComplete: Boolean get() = !hasMore || picked.isNotEmpty()

    /**
     * What is sent as `alsoIncludes` with [main], in tier order. Empty for "No" and for no real
     * main: "Not sure" has no list (`[]`, as iOS sends it).
     */
    fun alsoIncludes(main: MediaFormat?): List<MediaFormat> =
        if (main == null || !main.isKnown || !hasMore) emptyList() else inTierOrder(picked - main)

    /** No forgets the picks, so a later Yes starts with none. */
    fun answering(yes: Boolean): CaseAnswer = if (yes) copy(hasMore = true) else CaseAnswer()

    fun toggling(format: MediaFormat): CaseAnswer = copy(picked = if (format in picked) picked - format else picked + format)

    /** A new main format leaves the picks; no real main ("Not sure" or none) resets the answer to No. */
    fun withMain(main: MediaFormat?): CaseAnswer = if (main == null || !main.isKnown) CaseAnswer() else copy(picked = picked - main)

    companion object {
        const val QUESTION = "Anything else in the case?"

        /** Under a "Yes" with nothing picked (iOS's words). */
        const val HOLD_HINT = "Choose what else is in the case, or answer No."

        /** A copy's list as the edit sheet opens on it: Yes and its chips when it has one, else No. */
        fun of(alsoIncludes: Collection<MediaFormat>): CaseAnswer {
            val known = alsoIncludes.filterTo(LinkedHashSet()) { it.isKnown }
            return if (known.isEmpty()) CaseAnswer() else CaseAnswer(hasMore = true, picked = known)
        }
    }
}

/**
 * The case's formats as one line, highest tier first (iOS CLI-32): "4K UHD + Blu-Ray + Digital".
 * Sorting the whole case is the server's rule, so a pick of DVD with 4K reads "4K UHD + DVD"
 * before it is saved. A null [main] (nobody has named a format) reads "Not sure".
 *
 * [caseFormatsText] does the same for a main format the app can only name as text, from
 * server data, where the main format is the highest tier already.
 */
fun caseFormatsText(main: MediaFormat?, alsoIncludes: Collection<MediaFormat>): String =
    if (main == null || !main.isKnown) {
        NOT_SURE_FORMAT
    } else {
        inTierOrder(alsoIncludes.filter { it.isKnown }.toSet() + main).joinToString(" + ") { it.displayName }
    }

/** A library copy's case as one line; a copy whose format is `UNKNOWN` reads "Not sure" (CLI-57). */
val LibraryItemImpl.caseText: String get() = caseFormatsText(format, alsoIncludes)

/** A format nobody has named (`UNKNOWN`), as the app shows it. */
val NOT_SURE_FORMAT = MediaFormat.UNKNOWN.displayName

/**
 * "Anything else in the case?" under a format menu: the No | Yes control and, for "Yes", a chip
 * for every other format in the menu's own order (as iOS and the dispute form list them), and
 * [CaseAnswer.HOLD_HINT] under them until one is picked. Nothing shows while [main] is null.
 */
@Composable
fun CaseFormatsQuestion(
    main: MediaFormat?,
    answer: CaseAnswer,
    onChange: (CaseAnswer) -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    if (main == null || !main.isKnown) return
    Column(modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.5f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { FormLabel(CaseAnswer.QUESTION) }
            Spacer(Modifier.width(12.dp))
            SegmentedPicker(
                options = ANSWERS,
                selected = answer.hasMore,
                label = { if (it) "Yes" else "No" },
                onSelect = { yes -> if (enabled) onChange(answer.answering(yes)) },
                modifier = Modifier.width(112.dp),
            )
        }
        if (answer.hasMore) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                MediaFormat.known.filter { it != main }.forEach { format ->
                    TagChip(format.displayName, isSelected = format in answer.picked, enabled = enabled) { onChange(answer.toggling(format)) }
                }
            }
            // Save waits for a pick or a No, and says so where the user acts.
            if (!answer.isComplete) FieldNote(CaseAnswer.HOLD_HINT)
        }
    }
}

private val ANSWERS = listOf(false, true)

@Preview(showBackground = true, backgroundColor = 0xFFF2F2F7, widthDp = 360)
@Composable
private fun CaseFormatsQuestionPreview() {
    FlykPicksTheme {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.fillMaxWidth().sheetCard().padding(14.dp)) {
                CaseFormatsQuestion(MediaFormat.BLURAY, CaseAnswer(), {}, enabled = true)
            }
            Column(Modifier.fillMaxWidth().sheetCard().padding(14.dp)) {
                CaseFormatsQuestion(MediaFormat.UHD_4K, CaseAnswer(hasMore = true, picked = setOf(MediaFormat.BLURAY, MediaFormat.DIGITAL)), {}, enabled = true)
            }
        }
    }
}
