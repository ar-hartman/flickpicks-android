package com.flykpicks.android.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flykpicks.android.model.BarcodeScan
import com.flykpicks.android.model.EditionDTO
import com.flykpicks.android.model.SeasonSummaryDTO
import com.flykpicks.android.model.TitleRelease
import com.flykpicks.android.model.enums.ItemCondition
import com.flykpicks.android.model.enums.MediaFormat
import com.flykpicks.android.model.seasonRunsText
import com.flykpicks.android.model.summary
import com.flykpicks.android.ui.screens.search.BackPhotoCheck
import com.flykpicks.android.ui.screens.search.BackPhotoNote
import com.flykpicks.android.ui.screens.search.CaseAnswer
import com.flykpicks.android.ui.screens.search.CaseFormatsQuestion
import com.flykpicks.android.ui.screens.search.CasePhotos
import com.flykpicks.android.ui.screens.search.DiscPhotoKind
import com.flykpicks.android.ui.screens.search.FieldNote
import com.flykpicks.android.ui.screens.search.PhotoSlot
import com.flykpicks.android.ui.screens.search.SectionLabel
import com.flykpicks.android.ui.screens.search.caseFormatsText
import com.flykpicks.android.ui.theme.FlykColors
import com.flykpicks.android.ui.theme.FlykPicksTheme
import com.flykpicks.android.ui.theme.FlykType
import com.flykpicks.android.ui.theme.SerifFamily
import com.flykpicks.android.util.countdownText
import java.time.Instant

/**
 * One add (EP-039): a copy in [format] and [condition].
 *
 * [seasons] are a series' seasons, null for a movie and for a whole series ([selectAllSeasons]).
 * [alsoIncludes] is the answer to "Anything else in the case?" (LIB-11), in tier order, `[]` for
 * "No"; null when the add didn't ask, because the copy takes its release's formats (a scan, or a
 * pick, of a release whose format is known). [upc] is a scan's barcode and [mediaReleaseId] a
 * release picked from the title's list (DEC-26); an add sends one at most.
 */
data class AddToLibraryRequest(
    val format: MediaFormat,
    val condition: ItemCondition,
    val seasons: List<Int>?,
    val alsoIncludes: List<MediaFormat>? = emptyList(),
    /** A whole series. Never on a movie: that is `400 invalid_seasons` (CLI-74). */
    val selectAllSeasons: Boolean = false,
    val upc: String? = null,
    val mediaReleaseId: String? = null,
)

/** A title add's releases (EP-030b, DEC-26), as the add sheet's first step shows them (CLI-62). */
sealed interface ReleaseList {
    data object Loading : ReleaseList

    /** The read failed (anything but a 404): "Try Again", with "None of these" still offered. */
    data object Failed : ReleaseList

    data class Loaded(val releases: List<TitleRelease>) : ReleaseList
}

/** The answer to "Which release do you have?". */
sealed interface ReleaseChoice {
    data class Picked(val release: TitleRelease) : ReleaseChoice

    data object NoneOfThese : ReleaseChoice
}

/** What Save is waiting for, above it. */
data class SaveHint(val text: String, val isProblem: Boolean = false)

/**
 * Everything [AddToLibrarySheet] shows (iOS `AddToLibrarySheet`'s state and `AddSelection`). The
 * screen's ViewModel holds it, so a save in flight survives rotation.
 *
 * Three kinds of add, as iOS CLI-27 and CLI-33 make them (agreed for CLI-62, 2026-12-24):
 * - **A scan's** ([scan]) sends the barcode. A known format is the release's, shown read-only,
 *   and isn't asked about. An `UNKNOWN` one shows the picker, and naming a real format there needs
 *   photos of the case (DEC-45 (7)).
 * - **A title add with releases on file** starts on the list ([releases], [choice] null). A pick
 *   sends its `mediaReleaseId`, and its known format and seasons are shown read-only; "None of
 *   these" is a title add as below.
 * - **A title add** picks the format (nothing preselected, DEC-09). A series with "All Seasons"
 *   off picks seasons, confirms them, and gives each its own format and condition.
 *
 * Each picked format is asked "Anything else in the case?" (DEC-34, iOS CLI-32): [case] for one
 * copy, [seasonCases] for each picked season.
 */
data class AddToLibraryState(
    val isTV: Boolean,
    /** A scan's add; null for a title add. */
    val scan: BarcodeScan? = null,
    /** A title add's releases; null on a scan's add, and when the title has none (no step). */
    val releases: ReleaseList? = null,
    /** Null while the list shows. */
    val choice: ReleaseChoice? = null,
    /** Why the list shows again, or was skipped after all (a release that moved, CLI-33 (3)). */
    val releaseNotice: String? = null,
    /**
     * The server answered that the scanned release has no format after all (`photo_required`):
     * the add names it, so the picker shows, opened on the scan's case.
     */
    val releaseFormatOpen: Boolean = false,
    /** The copy's format when the user picks it: null until picked, "Not sure" included (DEC-09). */
    val format: MediaFormat? = null,
    val condition: ItemCondition = DEFAULT_CONDITION,
    val allSeasons: Boolean = true,
    val selectedSeasons: Set<Int> = emptySet(),
    /** The picks are confirmed: each shows its own format and condition, on a title add. */
    val seasonsConfirmed: Boolean = false,
    val seasonFormats: Map<Int, MediaFormat> = emptyMap(),
    val seasonConditions: Map<Int, ItemCondition> = emptyMap(),
    /** The answer for [format]: what else is in the copy's case. */
    val case: CaseAnswer = CaseAnswer(),
    /** Each picked season's answer, for its own format; No when absent. */
    val seasonCases: Map<Int, CaseAnswer> = emptyMap(),
    val isSaving: Boolean = false,
    val errorMessage: String? = null,
    /**
     * After a 429, when Save can be tried again (DEC-41: adding a whole series spends the `media`
     * budget). The selection stays as it was; Save waits until then.
     */
    val retryAt: Instant? = null,
) {
    /** The release picked from the list, if one was. */
    val picked: TitleRelease? get() = (choice as? ReleaseChoice.Picked)?.release

    /** The sheet is on its first step: "Which release do you have?". */
    val showsReleaseList: Boolean get() = releases != null && choice == null

    /** The release card's "Change" has a list to go back to: one with rows, or a failed read to try again. */
    val canChangeRelease: Boolean
        get() = releases is ReleaseList.Failed || (releases as? ReleaseList.Loaded)?.releases?.isNotEmpty() == true

    /**
     * The copy's format when it's its release's: a scan's or a pick's known one. It's shown
     * read-only, and the add doesn't ask what else is in the case. Null otherwise.
     */
    val releaseFormat: MediaFormat?
        get() = if (scan != null) scan.format.takeIf { it.isKnown && !releaseFormatOpen } else picked?.format?.takeIf { it.isKnown }

    /** [releaseFormat]'s case: the release's other formats. */
    val releaseAlsoIncludes: List<MediaFormat> get() = scan?.alsoIncludes ?: picked?.alsoIncludes.orEmpty()

    /** Under [releaseFormat]: where it came from. */
    val releaseFormatSource: String get() = if (scan != null) FROM_BARCODE else FROM_RELEASE

    /** Every add whose format is picked asks "Anything else in the case?". */
    val asksCase: Boolean get() = releaseFormat == null

    /** A picked release's seasons, which the copy gets (the server applies them anyway). */
    val fixedSeasons: List<Int>? get() = picked?.seasons?.takeIf { isTV && it.isNotEmpty() }

    /** Each season gets its own format and condition only on a title add: a release is one case. */
    val picksPerSeason: Boolean get() = isTV && !allSeasons && scan == null && picked == null

    /** A real format picked for a scanned release nobody has named one for: photos of the case go with it. */
    val namesReleaseFormat: Boolean get() = scan != null && releaseFormat == null && format?.isKnown == true

    /** Save has everything it needs but, when [namesReleaseFormat], the photos. */
    val canSave: Boolean get() = requests() != null

    /** Every "Yes" shown has a format picked under it. A "Yes" with none holds Save, with [CaseAnswer.HOLD_HINT]. */
    val casesAnswered: Boolean get() = !waitsForCase

    private val waitsForCase: Boolean
        get() = asksCase && if (picksPerSeason) {
            seasonsConfirmed && selectedSeasons.any { seasonFormats[it] != null && !caseOf(it).isComplete }
        } else {
            mainFormat != null && !case.isComplete
        }

    private val mainFormat: MediaFormat? get() = releaseFormat ?: format

    fun formatOf(season: Int): MediaFormat? = seasonFormats[season]

    fun conditionOf(season: Int): ItemCondition = seasonConditions[season] ?: DEFAULT_CONDITION

    fun caseOf(season: Int): CaseAnswer = seasonCases[season] ?: CaseAnswer()

    /** A new format keeps the answer, less the format itself; "Not sure" resets it to No. */
    fun withFormat(format: MediaFormat) = copy(format = format, case = case.withMain(format))

    /** Turning "All Seasons" back on forgets the picks, as on iOS. */
    fun withAllSeasons(on: Boolean): AddToLibraryState =
        if (on) {
            copy(
                allSeasons = true, selectedSeasons = emptySet(), seasonsConfirmed = false,
                seasonFormats = emptyMap(), seasonConditions = emptyMap(), seasonCases = emptyMap(),
            )
        } else {
            copy(allSeasons = false)
        }

    fun toggling(season: Int): AddToLibraryState =
        copy(selectedSeasons = if (season in selectedSeasons) selectedSeasons - season else selectedSeasons + season)

    fun withSeasonFormat(season: Int, format: MediaFormat) =
        copy(seasonFormats = seasonFormats + (season to format), seasonCases = seasonCases + (season to caseOf(season).withMain(format)))

    fun withSeasonCase(season: Int, answer: CaseAnswer) = copy(seasonCases = seasonCases + (season to answer))

    fun withSeasonCondition(season: Int, condition: ItemCondition) = copy(seasonConditions = seasonConditions + (season to condition))

    /**
     * A release picked from the list, or "None of these". What was picked under the last choice
     * (the format, the case's answer, the seasons) is forgotten; the condition stays (CLI-33).
     */
    fun choosing(choice: ReleaseChoice): AddToLibraryState = freshDetails().copy(choice = choice)

    /** "Change": back to the list, forgetting what was picked under the release, as [choosing] does. */
    fun changingRelease(): AddToLibraryState = freshDetails()

    private fun freshDetails() = AddToLibraryState(isTV = isTV, scan = scan, releases = releases, condition = condition, retryAt = retryAt)

    /**
     * What Save sends, as iOS does, or null while something is still to pick: one copy for a
     * film, a whole series, a release's seasons or a scan; on a title add of some seasons, one
     * copy per format, case and condition, holding the seasons picked with them, lowest first.
     */
    fun requests(): List<AddToLibraryRequest>? {
        if (showsReleaseList) return null
        val main = mainFormat
        if (!isTV) return main?.let { one(it, case, condition, seasons = null, all = false) }?.let(::listOf)
        fixedSeasons?.let { seasons -> return main?.let { one(it, case, condition, seasons, all = false) }?.let(::listOf) }
        if (allSeasons) return main?.let { one(it, case, condition, seasons = null, all = true) }?.let(::listOf)
        if (!seasonsConfirmed || selectedSeasons.isEmpty()) return null
        if (!picksPerSeason) return main?.let { one(it, case, condition, selectedSeasons.sorted(), all = false) }?.let(::listOf)
        val perSeason = selectedSeasons.sorted().map { season ->
            val format = formatOf(season) ?: return null
            one(format, caseOf(season), conditionOf(season), listOf(season), all = false) ?: return null
        }
        return perSeason.groupBy { it.copy(seasons = null) }.map { (copy, adds) -> copy.copy(seasons = adds.flatMap { it.seasons.orEmpty() }) }
    }

    private fun one(format: MediaFormat, answer: CaseAnswer, condition: ItemCondition, seasons: List<Int>?, all: Boolean): AddToLibraryRequest? {
        if (asksCase && !answer.isComplete) return null
        return AddToLibraryRequest(
            format = format,
            condition = condition,
            seasons = seasons,
            alsoIncludes = if (asksCase) answer.alsoIncludes(format) else null,
            selectAllSeasons = all,
            upc = scan?.upc,
            mediaReleaseId = picked?.mediaReleaseId,
        )
    }

    /** What's still to do before Save, if anything (iOS's footer hint, in its order). */
    fun saveHint(photosReady: Boolean): SaveHint? {
        if (showsReleaseList) return null
        if (isTV && fixedSeasons == null && !allSeasons) {
            if (selectedSeasons.isEmpty()) return SaveHint("Select at least one season to continue.", isProblem = true)
            if (!seasonsConfirmed) return SaveHint("Confirm your season selection above to continue.")
        }
        if (requests() == null) {
            if (waitsForCase) return SaveHint(CaseAnswer.HOLD_HINT)
            return SaveHint(if (picksPerSeason) "Choose each season’s format, or Not sure, to continue." else "Choose a format, or Not sure, to continue.")
        }
        if (namesReleaseFormat && !photosReady) return SaveHint("Add both photos to continue, or choose Not sure.")
        return null
    }

    companion object {
        /**
         * "Not sure" (user, 2026-12-24, for both apps): a copy saved without touching the menu is
         * sent as `UNKNOWN`, not as a grade nobody picked (DEC-44, CLI-58).
         */
        val DEFAULT_CONDITION = ItemCondition.UNKNOWN

        const val FROM_BARCODE = "From this disc’s barcode."
        const val FROM_RELEASE = "From the release you chose."

        /** Above the list re-read after a 422 `release_not_for_title`, when it's empty now (CLI-33 (3)). */
        const val RELEASE_GONE_NOTICE = "That release has moved to another title. Choose the format yourself."
    }
}

/** The fill-in add's photos, as the sheet shows them (DEC-45 (7), CLI-62). */
@Immutable
data class FillInPhotosUi(
    /** Each photo taken, as its thumbnail (null when none could be drawn). */
    val thumbnails: Map<DiscPhotoKind, ImageBitmap?> = emptyMap(),
    val preparing: DiscPhotoKind? = null,
    val error: String? = null,
    val backCheck: BackPhotoCheck? = null,
    /** Both are there, and neither is still being prepared. */
    val ready: Boolean = false,
)

/** What the add sheet can do besides editing its state. */
class AddSheetActions(
    val onEdit: ((AddToLibraryState) -> AddToLibraryState) -> Unit = {},
    val onRetryReleases: () -> Unit = {},
    val onSave: () -> Unit = {},
    val onCancel: () -> Unit = {},
    val onTakePhoto: (DiscPhotoKind) -> Unit = {},
    val onChoosePhoto: (DiscPhotoKind) -> Unit = {},
    val onRemovePhoto: (DiscPhotoKind) -> Unit = {},
)

/**
 * Add a title from Discover to the library (iOS `AddToLibrarySheet`, blueprint §11.17). For a
 * series, [seasons] lists every season the catalog has. [tagLabels] name the releases' edition
 * tags. The sheet can't be dismissed while saving.
 */
@Composable
fun AddToLibrarySheet(
    title: String,
    posterUrl: String?,
    state: AddToLibraryState,
    seasons: List<SeasonSummaryDTO>,
    seasonsLoading: Boolean,
    actions: AddSheetActions,
    photos: FillInPhotosUi = FillInPhotosUi(),
    tagLabels: Map<String, String> = emptyMap(),
) {
    GroupedSheet(isBusy = state.isSaving, onDismiss = actions.onCancel) {
        AddToLibraryContent(title, posterUrl, state, seasons, seasonsLoading, actions, photos, tagLabels)
    }
}

@Composable
internal fun AddToLibraryContent(
    title: String,
    posterUrl: String?,
    state: AddToLibraryState,
    seasons: List<SeasonSummaryDTO>,
    seasonsLoading: Boolean,
    actions: AddSheetActions,
    photos: FillInPhotosUi = FillInPhotosUi(),
    tagLabels: Map<String, String> = emptyMap(),
) {
    val enabled = !state.isSaving
    val onEdit = actions.onEdit
    Column(
        Modifier
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SheetTopBar("Add to Inventory", actions.onCancel, enabled)
        SheetTitleCard(title, posterUrl, subtitle = "Choose details for your copy", detail = state.scan?.let { "Barcode ${it.upc}" })

        state.releaseNotice?.let { SheetErrorCard(it) }

        if (state.showsReleaseList) {
            ReleaseListCard(state.releases ?: ReleaseList.Loading, state.isTV, tagLabels, onEdit, actions.onRetryReleases)
        } else {
            state.choice?.let { ReleaseCard(it, state.isTV, tagLabels, canChange = state.canChangeRelease, enabled) { onEdit { s -> s.changingRelease() } } }

            if (!state.picksPerSeason) FormatCard(state, enabled, onEdit)

            if (state.isTV) {
                val fixed = state.fixedSeasons
                if (fixed != null) FixedSeasonsCard(fixed) else SeasonsCard(state, seasons, seasonsLoading, onEdit)
            }

            if (state.namesReleaseFormat) FillInPhotosCard(photos, enabled, actions)

            state.errorMessage?.let { SheetErrorCard(it) }
        }

        Column(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // The list's rows move on; Save waits for the details (agreed with iOS CLI-33).
            if (!state.showsReleaseList) {
                state.saveHint(photos.ready)?.let {
                    Hint(it.text, if (it.isProblem) FlykColors.DangerRed.copy(alpha = 0.75f) else FlykColors.Ink.copy(alpha = 0.5f))
                }
                val waitSeconds = rememberSecondsUntil(state.retryAt)
                val canSave = state.canSave && (!state.namesReleaseFormat || photos.ready)
                DecoButton(onClick = actions.onSave, enabled = enabled && canSave && waitSeconds == 0) {
                    if (state.isSaving) CircularProgressIndicator(Modifier.size(14.dp), color = FlykColors.Ink, strokeWidth = 2.dp)
                    Text(
                        when {
                            state.isSaving -> "Saving..."
                            waitSeconds > 0 -> "Try again in ${countdownText(waitSeconds)}"
                            else -> "Save"
                        },
                    )
                }
            }
            TextButton(onClick = actions.onCancel, enabled = enabled) {
                Text(
                    "Not now",
                    style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold),
                    color = FlykColors.Ink.copy(alpha = if (enabled) 0.7f else 0.3f),
                )
            }
        }
    }
}

/** "Which release do you have?": the title's releases, then "None of these" (CLI-33 (2)). */
@Composable
private fun ReleaseListCard(
    releases: ReleaseList,
    isTV: Boolean,
    tagLabels: Map<String, String>,
    onEdit: ((AddToLibraryState) -> AddToLibraryState) -> Unit,
    onRetry: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().sheetCard().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                "Which release do you have?",
                style = FlykType.Headline.copy(fontFamily = SerifFamily, fontWeight = FontWeight.Bold),
                color = FlykColors.Ink,
            )
            Text("Match the barcode on your case.", style = FlykType.Footnote, color = FlykColors.InkMuted)
        }
        when (releases) {
            ReleaseList.Loading -> {
                CardDivider()
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), color = FlykColors.InkMuted, strokeWidth = 2.dp)
                    Text("Looking for releases of this title…", style = FlykType.Subheadline, color = FlykColors.InkMuted)
                }
            }
            ReleaseList.Failed -> {
                CardDivider()
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Couldn’t load this title’s releases.", style = FlykType.Subheadline, color = FlykColors.Ink.copy(alpha = 0.75f))
                    BrassLink("Try Again", enabled = true, small = false, onClick = onRetry)
                }
            }
            is ReleaseList.Loaded -> releases.releases.forEach { release ->
                CardDivider()
                ChoiceRow(onClick = { onEdit { it.choosing(ReleaseChoice.Picked(release)) } }, clickLabel = "Choose this release") {
                    ReleaseLinesView(release.lines(tagLabels, isTV))
                }
            }
        }
        // Not while loading, as on iOS: a failed read still offers it, so the add is never blocked.
        if (releases != ReleaseList.Loading) {
            CardDivider()
            ChoiceRow(onClick = { onEdit { it.choosing(ReleaseChoice.NoneOfThese) } }, clickLabel = "Choose the format yourself") {
                Text(NONE_OF_THESE, style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold), color = FlykColors.Ink)
                Text("Choose the format yourself.", style = FlykType.Caption, color = FlykColors.InkMuted)
            }
        }
    }
}

/** A row of the list that moves on when tapped. */
@Composable
private fun ChoiceRow(onClick: () -> Unit, clickLabel: String, content: @Composable () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClickLabel = clickLabel, onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) { content() }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = FlykColors.Ink.copy(alpha = 0.3f))
    }
}

/** A release's lines, as the list and the release card show them (agreed with iOS CLI-33). */
@Immutable
internal data class ReleaseLines(
    /** "4K UHD + Blu-Ray", or "Format not named yet". */
    val formats: String,
    /** "Barcode 012345678905", as the case prints it. */
    val barcode: String,
    /** The edition as "Title Found" shows it: name · tags · label. */
    val edition: String?,
    /** "Region A · 2 discs", each only when known (discs only past one). */
    val regionAndDiscs: String?,
    /** A series' "Seasons 1–3, 5". */
    val seasons: String?,
)

internal fun TitleRelease.lines(tagLabels: Map<String, String>, isSeries: Boolean) = ReleaseLines(
    formats = if (format.isKnown) caseFormatsText(format, alsoIncludes) else FORMAT_NOT_NAMED,
    barcode = "Barcode $upc",
    edition = edition?.summary(tagLabels),
    regionAndDiscs = edition?.regionAndDiscs(),
    seasons = seasons.takeIf { isSeries && it.isNotEmpty() }?.let(::seasonRunsText),
)

private fun EditionDTO.regionAndDiscs(): String? =
    listOfNotNull(
        regionCode?.trim()?.takeIf { it.isNotEmpty() }?.let { "Region $it" },
        discCount?.takeIf { it > 1 }?.let { "$it discs" },
    ).joinToString(" · ").ifEmpty { null }

@Composable
private fun ReleaseLinesView(lines: ReleaseLines) {
    Text(lines.formats, style = FlykType.Subheadline.copy(fontWeight = FontWeight.Bold), color = FlykColors.Ink)
    Text(lines.barcode, style = FlykType.Caption.copy(fontFamily = FontFamily.Monospace), color = FlykColors.Ink.copy(alpha = 0.6f))
    lines.edition?.let { Text(it, style = FlykType.Caption, color = FlykColors.Ink.copy(alpha = 0.7f)) }
    lines.regionAndDiscs?.let { Text(it, style = FlykType.Caption, color = FlykColors.InkMuted) }
    lines.seasons?.let { Text(it, style = FlykType.Caption, color = FlykColors.InkMuted) }
}

/** The details step's "RELEASE" card: the release picked, or "None of these", and "Change". */
@Composable
private fun ReleaseCard(
    choice: ReleaseChoice,
    isTV: Boolean,
    tagLabels: Map<String, String>,
    canChange: Boolean,
    enabled: Boolean,
    onChange: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().sheetCard().padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { SectionLabel("RELEASE") }
            if (canChange) BrassLink("Change", enabled, small = true, onClick = onChange)
        }
        when (choice) {
            is ReleaseChoice.Picked -> ReleaseLinesView(choice.release.lines(tagLabels, isTV))
            ReleaseChoice.NoneOfThese -> Text(NONE_OF_THESE, style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold), color = FlykColors.Ink)
        }
    }
}

/** The copy's format (the release's, read-only, or the picker and the case question) and its condition. */
@Composable
private fun FormatCard(state: AddToLibraryState, enabled: Boolean, onEdit: ((AddToLibraryState) -> AddToLibraryState) -> Unit) {
    Column(
        Modifier.fillMaxWidth().sheetCard().padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val releaseFormat = state.releaseFormat
        if (releaseFormat != null) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ReadOnlyRow("Format", caseFormatsText(releaseFormat, state.releaseAlsoIncludes))
                Text(state.releaseFormatSource, style = FlykType.Caption, color = FlykColors.Ink.copy(alpha = 0.5f))
            }
        } else {
            // Nothing preselected, and "Not sure" last (DEC-09, as iOS CLI-27 lists it).
            PickerRow<MediaFormat?>(
                "Format", state.format, MediaFormat.menu, { it?.displayName ?: CHOOSE }, { f -> f?.let { onEdit { s -> s.withFormat(it) } } },
                enabled, dividerBefore = MediaFormat.UNKNOWN,
            )
            CaseFormatsQuestion(state.format, state.case, { answer -> onEdit { it.copy(case = answer) } }, enabled)
        }
        CardDivider()
        PickerRow(
            "Condition", state.condition, ItemCondition.entries, { it.displayName }, { c -> onEdit { it.copy(condition = c) } },
            enabled, dividerBefore = ItemCondition.UNKNOWN,
        )
    }
}

/** A picked release's seasons, which the copy gets: read-only, with no toggle. */
@Composable
private fun FixedSeasonsCard(seasons: List<Int>) {
    Column(Modifier.fillMaxWidth().sheetCard().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            "Seasons",
            style = FlykType.Caption.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp),
            color = FlykColors.Ink.copy(alpha = 0.5f),
        )
        Text(seasonRunsText(seasons), style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold), color = FlykColors.Ink)
        Text(AddToLibraryState.FROM_RELEASE, style = FlykType.Caption, color = FlykColors.Ink.copy(alpha = 0.5f))
    }
}

/** "All Seasons", or the seasons to pick from, or the picked seasons (with their formats and conditions on a title add). */
@Composable
private fun SeasonsCard(
    state: AddToLibraryState,
    seasons: List<SeasonSummaryDTO>,
    seasonsLoading: Boolean,
    onEdit: ((AddToLibraryState) -> AddToLibraryState) -> Unit,
) {
    val enabled = !state.isSaving
    Column(
        Modifier.fillMaxWidth().sheetCard().padding(14.dp).alpha(if (enabled) 1f else 0.5f),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "Seasons",
                    style = FlykType.Caption.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp),
                    color = FlykColors.Ink.copy(alpha = 0.5f),
                )
                Text("All Seasons", style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold), color = FlykColors.Ink)
            }
            Switch(
                checked = state.allSeasons,
                onCheckedChange = { on -> onEdit { it.withAllSeasons(on) } },
                enabled = enabled,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = FlykColors.Brass,
                    checkedBorderColor = Color.Transparent,
                    uncheckedThumbColor = Color.White,
                    uncheckedTrackColor = FlykColors.Ink.copy(alpha = 0.12f),
                    uncheckedBorderColor = Color.Transparent,
                ),
            )
        }

        if (!state.allSeasons) {
            CardDivider()
            when {
                seasons.isEmpty() -> Text(
                    if (seasonsLoading) "Loading seasons…" else "Season list unavailable. Enable All Seasons to proceed.",
                    style = FlykType.Caption,
                    color = FlykColors.Ink.copy(alpha = 0.45f),
                )
                !state.seasonsConfirmed -> {
                    Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                        seasons.forEachIndexed { index, season ->
                            SeasonToggleRow(season, selected = season.seasonNumber in state.selectedSeasons, enabled) {
                                onEdit { it.toggling(season.seasonNumber) }
                            }
                            if (index < seasons.lastIndex) {
                                HorizontalDivider(Modifier.padding(start = 36.dp), color = separator(opacity = 0.2f))
                            }
                        }
                    }
                    if (state.selectedSeasons.isNotEmpty()) {
                        CardDivider()
                        val count = state.selectedSeasons.size
                        BrassLink(
                            "Confirm $count Season${if (count == 1) "" else "s"} →",
                            enabled,
                            Modifier.fillMaxWidth(),
                        ) { onEdit { it.copy(seasonsConfirmed = true) } }
                    }
                }
                else -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val count = state.selectedSeasons.size
                        Text(
                            "$count Season${if (count == 1) "" else "s"} Selected",
                            modifier = Modifier.weight(1f),
                            style = FlykType.Subheadline,
                            color = FlykColors.Ink.copy(alpha = 0.6f),
                        )
                        BrassLink("Change", enabled, small = true) { onEdit { it.copy(seasonsConfirmed = false) } }
                    }
                    if (state.picksPerSeason) {
                        state.selectedSeasons.sorted().forEach { season ->
                            CardDivider()
                            SeasonConfigRow(season, state, enabled, onEdit)
                        }
                    } else {
                        // One case (a scan or a release): its seasons share the format and condition above.
                        Text(seasonRunsText(state.selectedSeasons), style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold), color = FlykColors.Ink)
                    }
                }
            }
        }
    }
}

@Composable
private fun SeasonToggleRow(season: SeasonSummaryDTO, selected: Boolean, enabled: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = selected, enabled = enabled, role = Role.Checkbox, onValueChange = { onToggle() })
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (selected) Icons.Filled.CheckCircle else Icons.Outlined.Circle,
            contentDescription = null,
            tint = if (selected) FlykColors.Brass else FlykColors.Ink.copy(alpha = 0.25f),
            modifier = Modifier.size(22.dp),
        )
        Text("Season ${season.seasonNumber}", style = FlykType.Subheadline, color = FlykColors.Ink)
        Text("· ${season.episodeCount} ep", style = FlykType.Caption, color = FlykColors.Ink.copy(alpha = 0.45f))
    }
}

@Composable
private fun SeasonConfigRow(
    season: Int,
    state: AddToLibraryState,
    enabled: Boolean,
    onEdit: ((AddToLibraryState) -> AddToLibraryState) -> Unit,
) {
    Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Season $season", style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold), color = FlykColors.Ink)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ValueMenu<MediaFormat?>(
                state.formatOf(season), MediaFormat.menu, { it?.displayName ?: CHOOSE },
                { f -> f?.let { onEdit { s -> s.withSeasonFormat(season, it) } } }, enabled, clickLabel = "Change season $season format",
                dividerBefore = MediaFormat.UNKNOWN,
            )
            ValueMenu(
                state.conditionOf(season), ItemCondition.entries, { it.displayName },
                { c -> onEdit { it.withSeasonCondition(season, c) } }, enabled, clickLabel = "Change season $season condition",
                dividerBefore = ItemCondition.UNKNOWN,
            )
        }
        // Each season is its own copy, so each is asked about its own case (iOS CLI-32).
        CaseFormatsQuestion(state.formatOf(season), state.caseOf(season), { answer -> onEdit { it.withSeasonCase(season, answer) } }, enabled)
    }
}

/** The case's front and back, when the add names the scanned release's format (DEC-45 (7)). */
@Composable
private fun FillInPhotosCard(photos: FillInPhotosUi, enabled: Boolean, actions: AddSheetActions) {
    Column(Modifier.fillMaxWidth().sheetCard().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionLabel("PHOTOS")
        Text(
            "Nobody has named this disc’s format yet. To name it, add photos of the case’s front and back; only our team sees them. Or choose Not sure.",
            style = FlykType.Footnote,
            color = FlykColors.InkMuted,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CasePhotos.FILL_IN.forEach { kind ->
                PhotoSlot(
                    kind = kind,
                    taken = kind in photos.thumbnails,
                    thumbnail = photos.thumbnails[kind],
                    isPreparing = photos.preparing == kind,
                    enabled = enabled && photos.preparing == null,
                    onTake = actions.onTakePhoto,
                    onChoose = actions.onChoosePhoto,
                    onRemove = actions.onRemovePhoto,
                )
            }
        }
        BackPhotoNote(photos.backCheck)
        photos.error?.let { FieldNote(it, isProblem = true) }
    }
}

@Composable
private fun CardDivider() {
    HorizontalDivider(color = separator(opacity = 0.35f))
}

/** iOS `Divider().opacity(x)`: the separator color, which is translucent already, faded further. */
private fun separator(opacity: Float) = FlykColors.GroupedSeparator.copy(alpha = FlykColors.GroupedSeparator.alpha * opacity)

@Composable
private fun Hint(text: String, color: Color) {
    Text(text, style = FlykType.Caption, color = color, textAlign = TextAlign.Center)
}

/** A text button in brass, centered in [modifier]. */
@Composable
private fun BrassLink(text: String, enabled: Boolean, modifier: Modifier = Modifier, small: Boolean = false, onClick: () -> Unit) {
    Text(
        text,
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 4.dp),
        style = (if (small) FlykType.Caption else FlykType.Subheadline).copy(fontWeight = FontWeight.SemiBold),
        color = FlykColors.Brass,
        textAlign = TextAlign.Center,
    )
}

/** A picker nothing has been picked in yet. */
private const val CHOOSE = "Choose"

internal const val NONE_OF_THESE = "None of these"

/** A release whose format nobody has named, in the list. */
internal const val FORMAT_NOT_NAMED = "Format not named yet"

private val PreviewSeasons = listOf(SeasonSummaryDTO(1, 8, null, null, 0.0), SeasonSummaryDTO(2, 22, null, null, 0.0), SeasonSummaryDTO(3, 18, null, null, 0.0))

private val PreviewReleases = listOf(
    TitleRelease(
        "r1", "012345678905", MediaFormat.UHD_4K, listOf(MediaFormat.BLURAY, MediaFormat.DIGITAL),
        EditionDTO(editionName = "Collector's Edition", studioLabel = "Criterion Collection", regionCode = "A", discCount = 3, outOfPrint = null),
        listOf(1, 2, 3),
    ),
    TitleRelease("r2", "5012345678900", MediaFormat.UNKNOWN, emptyList(), null, emptyList()),
)

@Preview(showBackground = true, backgroundColor = 0xFFF2F2F7, heightDp = 900)
@Composable
private fun AddToLibraryReleaseListPreview() {
    FlykPicksTheme {
        Column {
            Spacer(Modifier.size(12.dp))
            AddToLibraryContent(
                title = "Twin Peaks", posterUrl = null,
                state = AddToLibraryState(isTV = true, releases = ReleaseList.Loaded(PreviewReleases)),
                seasons = PreviewSeasons, seasonsLoading = false, actions = AddSheetActions(),
            )
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFFF2F2F7, heightDp = 900)
@Composable
private fun AddToLibraryPickedPreview() {
    FlykPicksTheme {
        Column {
            Spacer(Modifier.size(12.dp))
            AddToLibraryContent(
                title = "Twin Peaks", posterUrl = null,
                state = AddToLibraryState(isTV = true, releases = ReleaseList.Loaded(PreviewReleases), choice = ReleaseChoice.Picked(PreviewReleases.first())),
                seasons = PreviewSeasons, seasonsLoading = false, actions = AddSheetActions(),
            )
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFFF2F2F7, heightDp = 900)
@Composable
private fun AddToLibraryFillInPreview() {
    FlykPicksTheme {
        Column {
            Spacer(Modifier.size(12.dp))
            AddToLibraryContent(
                title = "Heat", posterUrl = null,
                state = AddToLibraryState(isTV = false, scan = BarcodeScan("012345678905", MediaFormat.UNKNOWN)).withFormat(MediaFormat.BLURAY),
                seasons = emptyList(), seasonsLoading = false, actions = AddSheetActions(),
            )
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFFF2F2F7, heightDp = 900)
@Composable
private fun AddToLibraryConfirmedPreview() {
    FlykPicksTheme {
        Column {
            Spacer(Modifier.size(12.dp))
            AddToLibraryContent(
                title = "Twin Peaks", posterUrl = null,
                state = AddToLibraryState(
                    isTV = true, allSeasons = false, selectedSeasons = setOf(1, 3), seasonsConfirmed = true,
                    seasonFormats = mapOf(3 to MediaFormat.DVD), seasonCases = mapOf(1 to CaseAnswer(hasMore = true, picked = setOf(MediaFormat.DIGITAL))),
                    errorMessage = "Added Season 1. No internet connection. Check your connection and try again.",
                ),
                seasons = PreviewSeasons, seasonsLoading = false, actions = AddSheetActions(),
            )
        }
    }
}
