package com.flykpicks.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.flykpicks.android.model.BarcodeDisputeDTO
import com.flykpicks.android.model.enums.ItemCondition
import com.flykpicks.android.model.enums.MediaFormat
import com.flykpicks.android.model.enums.NoLongerOwnedReason
import com.flykpicks.android.ui.screens.search.CaseAnswer
import com.flykpicks.android.ui.screens.search.CaseFormatsQuestion
import com.flykpicks.android.ui.screens.search.inTierOrder
import com.flykpicks.android.ui.theme.FlykColors
import com.flykpicks.android.ui.theme.FlykPicksTheme
import com.flykpicks.android.ui.theme.FlykType
import com.flykpicks.android.ui.theme.SerifFamily

/**
 * Everything [EditLibraryItemSheet] shows. The screen's ViewModel holds it, so a save in flight
 * survives rotation.
 */
data class EditLibraryItemState(
    val title: String,
    /** Null shows the placeholder, as iOS does when editing from a season. */
    val posterUrl: String?,
    val currentFormat: MediaFormat,
    val currentCondition: ItemCondition,
    val format: MediaFormat = currentFormat,
    val condition: ItemCondition = currentCondition,
    /** The copy's other formats as saved (LIB-11), in tier order. */
    val currentAlsoIncludes: List<MediaFormat> = emptyList(),
    /**
     * "Anything else in the case?" for a copy added by hand, opening on its saved list (iOS
     * CLI-32): Yes and its chips when it has one, else No.
     */
    val case: CaseAnswer = CaseAnswer.of(currentAlsoIncludes),
    /** Whether the sheet offers "Remove from library". */
    val canRemove: Boolean = false,
    val isSaving: Boolean = false,
    val isRemoving: Boolean = false,
    val errorMessage: String? = null,
    /**
     * A copy added by scanning its barcode (DEC-33): its format and edition are its release's,
     * shown read-only with a link to dispute them, and only its condition can change here.
     */
    val scanned: ScannedCopyDetails? = null,
    /** The discs flagged gone from the case as saved (LIB-14, DEC-34), in tier order. */
    val currentMissing: List<MediaFormat> = emptyList(),
    /** The switches turned on under "Missing from the case". Only those in [caseFormats] count. */
    val missing: Set<MediaFormat> = currentMissing.toSet(),
    /** The title's other copies, which stay when this one is removed (iOS's wording). */
    val otherCopies: Int = 0,
) {
    /** Format, case or condition differ from the copy's: Save sends EP-041. */
    val copyChanged: Boolean
        get() = format != currentFormat || condition != currentCondition || (scanned == null && alsoIncludes != inTierOrder(currentAlsoIncludes))

    /**
     * Every format in the case Save would leave, main disc first (CLI-34 (3)): a scanned copy's is
     * its release's; a hand-added copy's is the one picked on the sheet, so the switches follow an
     * unsaved change. Empty for "Not sure".
     */
    val caseFormats: List<MediaFormat>
        get() {
            val main = if (scanned != null) currentFormat else format
            if (!main.isKnown) return emptyList()
            val others = if (scanned != null) currentAlsoIncludes else case.alsoIncludes(format)
            return inTierOrder(others.filter { it.isKnown }.toSet() + main)
        }

    /** A case of one format has no switches: giving up its disc is a removal. */
    val showsMissing: Boolean get() = caseFormats.size >= 2

    /** What Save sends to EP-041b: the switches on, within the case, in tier order. */
    val missingToSend: List<MediaFormat> get() = caseFormats.filter { it in missing }

    /**
     * Whether Save sends EP-041b: the set differs from the saved one trimmed to the case being
     * saved, as the server trims it on EP-041.
     */
    val missingChanged: Boolean get() = missingToSend != caseFormats.filter { it in currentMissing }

    /** Every disc flagged: the server refuses it (`all_formats_missing`), so Save waits. */
    val allMissing: Boolean get() = showsMissing && missingToSend.size == caseFormats.size

    val hasChanges: Boolean get() = copyChanged || missingChanged
    val isBusy: Boolean get() = isSaving || isRemoving || scanned?.isPreparingDispute == true

    /**
     * A "Yes" with no format picked under it holds Save, as in the add sheet, and so does every
     * disc flagged missing.
     */
    val canSave: Boolean get() = hasChanges && !isBusy && (scanned != null || case.isComplete) && !allMissing

    fun togglingMissing(format: MediaFormat) = copy(missing = if (format in missing) missing - format else missing + format)

    /**
     * What Save sends as `alsoIncludes`. A copy added by hand always sends its answer, `[]` for
     * No (iOS CLI-32), so a list is never kept by leaving it out. A scanned copy sends none: its
     * case is its release's (`scanned_copy_locked`).
     */
    val alsoIncludes: List<MediaFormat>? get() = if (scanned != null) null else case.alsoIncludes(format)

    /** A new format keeps the case's answer, less the format itself. */
    fun withFormat(format: MediaFormat) = copy(format = format, case = case.withMain(format))
}

/** What a scanned copy's edit sheet shows in place of the format picker (CLI-60). */
data class ScannedCopyDetails(
    /** The case's formats, e.g. "4K UHD + Blu-Ray". */
    val formats: String,
    /** The release's edition as one line; null when it says nothing. */
    val edition: String?,
    /** The user's open report of the release, shown as under review. */
    val openDispute: BarcodeDisputeDTO?,
    /** The dispute link is reading the copy's release. */
    val isPreparingDispute: Boolean = false,
)

private val SheetCardShape = RoundedCornerShape(14.dp)

/**
 * Change a copy's format, condition or missing discs, or remove it (iOS `EditLibraryItemSheet`,
 * blueprint §11.18). [onRemove] is called once the user has said why (or skipped it): the reason,
 * or null. The sheet can't be dismissed while a save or removal is in flight.
 */
@Composable
fun EditLibraryItemSheet(
    state: EditLibraryItemState,
    onFormatChange: (MediaFormat) -> Unit,
    onConditionChange: (ItemCondition) -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
    onRemove: (NoLongerOwnedReason?) -> Unit,
    onDispute: () -> Unit = {},
    onCaseChange: (CaseAnswer) -> Unit = {},
    onMissingToggle: (MediaFormat) -> Unit = {},
) {
    GroupedSheet(isBusy = state.isBusy, onDismiss = onCancel) {
        EditLibraryItemContent(state, onFormatChange, onConditionChange, onSave, onCancel, onRemove, onDispute, onCaseChange, onMissingToggle)
    }
}

/**
 * The modal sheet the library's edit and add sheets and the profile editor sit in: full height,
 * on the grouped gray. It can't be dragged or tapped away while [isBusy].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GroupedSheet(isBusy: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val busy by rememberUpdatedState(isBusy)
    // One instance for the sheet's lifetime: the sheet state is keyed on it.
    val staysOpenWhileBusy = remember { { value: SheetValue -> value != SheetValue.Hidden || !busy } }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = staysOpenWhileBusy),
        containerColor = FlykColors.GroupedBackground,
        content = content,
    )
}

@Composable
private fun EditLibraryItemContent(
    state: EditLibraryItemState,
    onFormatChange: (MediaFormat) -> Unit,
    onConditionChange: (ItemCondition) -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
    onRemove: (NoLongerOwnedReason?) -> Unit,
    onDispute: () -> Unit = {},
    onCaseChange: (CaseAnswer) -> Unit = {},
    onMissingToggle: (MediaFormat) -> Unit = {},
) {
    var confirmingRemoval by rememberSaveable { mutableStateOf(false) }
    val scanned = state.scanned

    Column(
        Modifier
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SheetTopBar("Edit Details", onCancel, enabled = !state.isBusy)
        SheetTitleCard(state.title, state.posterUrl, subtitle = if (scanned != null) "Update condition" else "Update format or condition")

        Column(
            Modifier.fillMaxWidth().sheetCard().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (scanned != null) {
                // DEC-33: the release's, changed only by a dispute (EP-041 refuses another format).
                ReadOnlyRow("Format", scanned.formats)
                scanned.edition?.let {
                    HorizontalDivider(color = FlykColors.GroupedSeparator.copy(alpha = 0.1f))
                    ReadOnlyRow("Edition", it)
                }
                Text("From this disc’s barcode.", style = FlykType.Caption, color = FlykColors.Ink.copy(alpha = 0.5f))
            } else {
                PickerRow(
                    "Format", state.format, MediaFormat.menu, { it.displayName }, onFormatChange,
                    enabled = !state.isSaving, dividerBefore = MediaFormat.UNKNOWN,
                )
                CaseFormatsQuestion(state.format, state.case, onCaseChange, enabled = !state.isSaving)
            }
            HorizontalDivider(color = FlykColors.GroupedSeparator.copy(alpha = 0.1f))
            // The grades, then "Not sure" (DEC-44): a copy the server reads as UNKNOWN opens on it and is sent back as it.
            PickerRow(
                "Condition", state.condition, ItemCondition.entries, { it.displayName }, onConditionChange,
                enabled = !state.isSaving, dividerBefore = ItemCondition.UNKNOWN,
            )
        }

        if (state.showsMissing) {
            MissingDiscsCard(state, onMissingToggle, onRemoveInstead = { confirmingRemoval = true })
        }

        if (scanned != null) {
            DisputeSection(scanned.openDispute, scanned.isPreparingDispute, onDispute, Modifier.fillMaxWidth())
        }

        state.errorMessage?.let { SheetErrorCard(it) }

        Column(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            DecoButton(onClick = onSave, enabled = state.canSave) {
                if (state.isSaving) CircularProgressIndicator(Modifier.size(14.dp), color = FlykColors.Ink, strokeWidth = 2.dp)
                Text(if (state.isSaving) "Saving..." else "Save")
            }

            if (state.canRemove) {
                val shape = RoundedCornerShape(12.dp)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .alpha(if (state.isBusy && !state.isRemoving) 0.5f else 1f)
                        .clip(shape)
                        .background(FlykColors.DangerRed.copy(alpha = 0.10f))
                        .clickable(enabled = !state.isBusy, role = Role.Button) { confirmingRemoval = true }
                        .padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (state.isRemoving) {
                        CircularProgressIndicator(Modifier.size(14.dp), color = FlykColors.DangerRed, strokeWidth = 2.dp)
                    }
                    Icon(Icons.Outlined.Delete, contentDescription = null, tint = FlykColors.DangerRed, modifier = Modifier.size(18.dp))
                    Text(
                        when {
                            state.isRemoving -> "Removing..."
                            state.otherCopies > 0 -> "Remove this copy"
                            else -> "Remove from library"
                        },
                        style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold),
                        color = FlykColors.DangerRed,
                    )
                }
            }

            TextButton(onClick = onCancel, enabled = !state.isBusy) {
                Text(
                    "Cancel",
                    style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold),
                    color = FlykColors.Ink.copy(alpha = if (state.isBusy) 0.3f else 0.7f),
                )
            }
        }
    }

    if (confirmingRemoval) {
        RemoveCopyDialog(
            title = RemoveCopyText.title(state.otherCopies),
            message = RemoveCopyText.sheetMessage(state.otherCopies),
            onRemove = { reason ->
                confirmingRemoval = false
                onRemove(reason)
            },
            onCancel = { confirmingRemoval = false },
        )
    }
}

/** CLI-34 (3)'s words, the same on iOS. */
object MissingDiscsText {
    const val HEADING = "Missing from the case"
    const val HINT = "Turn on any disc or code that’s no longer in the case."
    const val ALL_MISSING = "Every disc is flagged missing. If nothing is left in the case, remove the copy instead."
    const val REMOVE_INSTEAD = "Remove Instead"
}

/**
 * A switch per format in the case, on for a disc gone from it (EP-041b), and, with every one on,
 * the note that points at removing the copy instead.
 */
@Composable
private fun MissingDiscsCard(state: EditLibraryItemState, onToggle: (MediaFormat) -> Unit, onRemoveInstead: () -> Unit) {
    Column(Modifier.fillMaxWidth().sheetCard().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            MissingDiscsText.HEADING,
            modifier = Modifier.semantics { heading() },
            style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold),
            color = FlykColors.Ink,
        )
        state.caseFormats.forEach { format ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = format in state.missing,
                        enabled = !state.isBusy,
                        role = Role.Switch,
                        onValueChange = { onToggle(format) },
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(format.displayName, Modifier.weight(1f), style = FlykType.Subheadline, color = FlykColors.Ink)
                // The row carries the toggle, so the switch itself takes no clicks of its own.
                Switch(checked = format in state.missing, onCheckedChange = null, enabled = !state.isBusy)
            }
        }
        Text(MissingDiscsText.HINT, style = FlykType.Caption, color = FlykColors.Ink.copy(alpha = 0.5f))
        if (state.allMissing) {
            Text(MissingDiscsText.ALL_MISSING, style = FlykType.Footnote, color = FlykColors.DangerRed)
            if (state.canRemove) {
                TextButton(onClick = onRemoveInstead, enabled = !state.isBusy) {
                    Text(
                        MissingDiscsText.REMOVE_INSTEAD,
                        style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold),
                        color = FlykColors.DangerRed,
                    )
                }
            }
        }
    }
}

internal fun Modifier.sheetCard(shape: RoundedCornerShape = SheetCardShape): Modifier = this
    .clip(shape)
    .background(FlykColors.GroupedCard)
    .border(1.dp, FlykColors.Ink.copy(alpha = 0.10f), shape)

/**
 * [cancelLabel] on the left (none when [onCancel] is null), the sheet's title centered (iOS inline
 * navigation title), and [action] (iOS's confirmation toolbar item) on the right. Like iOS, a
 * title too long to center between the buttons moves aside, then shortens with an ellipsis.
 */
@Composable
internal fun SheetTopBar(
    title: String,
    onCancel: (() -> Unit)?,
    enabled: Boolean,
    cancelLabel: String = "Cancel",
    action: (@Composable () -> Unit)? = null,
) {
    Layout(
        content = {
            Box {
                if (onCancel != null) {
                    TextButton(onClick = onCancel, enabled = enabled) {
                        Text(cancelLabel, style = FlykType.Body, color = FlykColors.Brass.copy(alpha = if (enabled) 1f else 0.4f))
                    }
                }
            }
            Text(
                title,
                modifier = Modifier.semantics { heading() },
                style = FlykType.Headline,
                color = FlykColors.Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Box { action?.invoke() }
        },
        modifier = Modifier.fillMaxWidth(),
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val leading = measurables[0].measure(loose)
        val trailing = measurables[2].measure(loose)
        val width = constraints.maxWidth
        val titleSpace = (width - leading.width - trailing.width).coerceAtLeast(0)
        val title = measurables[1].measure(loose.copy(maxWidth = titleSpace))
        val height = maxOf(leading.height, title.height, trailing.height)
        layout(width, height) {
            leading.place(0, (height - leading.height) / 2)
            trailing.place(width - trailing.width, (height - trailing.height) / 2)
            val centered = (width - title.width) / 2
            title.place(centered.coerceIn(leading.width, leading.width + titleSpace - title.width), (height - title.height) / 2)
        }
    }
}

/**
 * The poster thumbnail and the title, with a line saying what the sheet is for, and [detail] in
 * monospace under it (a scan's barcode, CLI-62).
 */
@Composable
internal fun SheetTitleCard(title: String, posterUrl: String?, subtitle: String, detail: String? = null) {
    Row(
        Modifier.fillMaxWidth().sheetCard().padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val thumbShape = RoundedCornerShape(10.dp)
        AsyncPosterImage(
            posterUrl = posterUrl,
            modifier = Modifier
                .size(width = 54.dp, height = 80.dp)
                .clip(thumbShape)
                .border(1.dp, FlykColors.Ink.copy(alpha = 0.12f), thumbShape),
        )
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                title,
                style = FlykType.Headline.copy(fontFamily = SerifFamily, fontWeight = FontWeight.Bold),
                color = FlykColors.Ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(subtitle, style = FlykType.Subheadline, color = FlykColors.InkMuted)
            detail?.let {
                Text(it, style = FlykType.Caption.copy(fontFamily = FontFamily.Monospace), color = FlykColors.Ink.copy(alpha = 0.5f))
            }
        }
    }
}

/** A failed request, in red on a card. */
@Composable
internal fun SheetErrorCard(message: String) {
    Row(
        Modifier.fillMaxWidth().sheetCard(RoundedCornerShape(12.dp)).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Filled.Warning, contentDescription = null, tint = FlykColors.DangerRed, modifier = Modifier.size(18.dp))
        Text(message, style = FlykType.Footnote, color = FlykColors.DangerRed)
    }
}

/** A label and a value that can't be changed here. */
@Composable
internal fun ReadOnlyRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold), color = FlykColors.Ink)
        Text(
            value,
            modifier = Modifier.weight(1f),
            style = FlykType.Subheadline.copy(fontWeight = FontWeight.Medium),
            color = FlykColors.Ink.copy(alpha = 0.7f),
            textAlign = TextAlign.End,
        )
    }
}

/** A label and the current value in brass; tapping the value opens a menu of [options]. */
@Composable
internal fun <T> PickerRow(
    label: String,
    selected: T,
    options: List<T>,
    name: (T) -> String,
    onSelect: (T) -> Unit,
    enabled: Boolean,
    dividerBefore: T? = null,
) {
    Row(Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.5f), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold), color = FlykColors.Ink)
        Spacer(Modifier.weight(1f))
        ValueMenu(selected, options, name, onSelect, enabled, clickLabel = "Change ${label.lowercase()}", dividerBefore = dividerBefore)
    }
}

/**
 * The current value in brass on a gray pill (iOS `Menu` label); tapping it opens a menu of
 * [options]. A divider goes above [dividerBefore], as iOS sets "Not sure" apart from the grades.
 */
@Composable
internal fun <T> ValueMenu(
    selected: T,
    options: List<T>,
    name: (T) -> String,
    onSelect: (T) -> Unit,
    enabled: Boolean,
    clickLabel: String,
    modifier: Modifier = Modifier,
    dividerBefore: T? = null,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        val shape = RoundedCornerShape(10.dp)
        Row(
            Modifier
                .clip(shape)
                .background(FlykColors.GroupedBackground)
                .clickable(enabled = enabled, onClickLabel = clickLabel, role = Role.DropdownList) { open = true }
                .padding(vertical = 8.dp, horizontal = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(name(selected), style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold), color = FlykColors.Brass)
            Icon(
                Icons.Filled.UnfoldMore,
                contentDescription = null,
                tint = FlykColors.Brass.copy(alpha = 0.85f),
                modifier = Modifier.size(16.dp),
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { option ->
                if (option == dividerBefore) HorizontalDivider()
                DropdownMenuItem(
                    text = { Text(name(option)) },
                    onClick = {
                        open = false
                        onSelect(option)
                    },
                )
            }
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFFF2F2F7)
@Composable
private fun EditLibraryItemSheetPreview() {
    FlykPicksTheme {
        Column {
            Spacer(Modifier.height(12.dp).width(1.dp))
            EditLibraryItemContent(
                state = EditLibraryItemState(
                    title = "The Third Man",
                    posterUrl = null,
                    currentFormat = MediaFormat.DVD,
                    currentCondition = ItemCondition.GOOD,
                    format = MediaFormat.BLURAY,
                    currentAlsoIncludes = listOf(MediaFormat.DIGITAL),
                    canRemove = true,
                    errorMessage = "No internet connection. Check your connection and try again.",
                ),
                onFormatChange = {}, onConditionChange = {}, onSave = {}, onCancel = {}, onRemove = {},
            )
        }
    }
}
