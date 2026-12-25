package com.flykpicks.android.ui.screens.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.flykpicks.android.api.endpoints.EditionTagDTO
import com.flykpicks.android.model.enums.MediaFormat
import com.flykpicks.android.ui.components.DecoButton
import com.flykpicks.android.ui.components.SheetErrorCard
import com.flykpicks.android.ui.components.ValueMenu
import com.flykpicks.android.ui.theme.FlykColors
import com.flykpicks.android.ui.theme.FlykPicksTheme
import com.flykpicks.android.ui.theme.FlykType

/** What the dispute form shows. */
@Immutable
data class DisputeFormUi(
    val form: BarcodeDisputeForm,
    val error: String? = null,
    val isSending: Boolean = false,
    val tags: List<EditionTagDTO> = emptyList(),
    val labelSuggestions: List<String> = emptyList(),
    val canSend: Boolean = false,
)

/** What the dispute form can do. */
class DisputeFormActions(
    val onEdit: ((DisputeFields) -> DisputeFields) -> Unit = {},
    val onToggleTag: (String) -> Unit = {},
    val onStudioLabel: (String) -> Unit = {},
    val onPickLabel: (String) -> Unit = {},
    val onSend: () -> Unit = {},
)

/** [editor]'s form as UI state; null while it's closed. */
fun BarcodeDisputeEditor.ui(): DisputeFormUi? = form?.let {
    DisputeFormUi(it, error, isSending, tags, labelSuggestions, canSend)
}

/** [editor]'s form actions; [onSend] is the owner's, which decides what a filed report does next. */
fun BarcodeDisputeEditor.actions(onSend: () -> Unit): DisputeFormActions = DisputeFormActions(
    onEdit = ::edit,
    onToggleTag = ::toggleTag,
    onStudioLabel = { setStudioLabel(it) },
    onPickLabel = ::pickLabel,
    onSend = onSend,
)

/**
 * "Report a Problem" (DEC-32, agreed with iOS CLI-31): the release's details as fields, filled
 * in, for the user to change what's wrong. Only what differs from the release is sent.
 */
@Composable
fun BarcodeDisputeFormContent(state: DisputeFormUi, actions: DisputeFormActions, modifier: Modifier = Modifier) {
    val form = state.form
    val fields = form.fields
    val enabled = !state.isSending
    val onEdit: ((DisputeFields) -> DisputeFields) -> Unit = { if (enabled) actions.onEdit(it) }
    Column(
        modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        state.error?.let { SheetErrorCard(it) }

        FormCard {
            SectionLabel("TITLE")
            FormInputRow("Title", "e.g. The Matrix", fields.title, { v -> onEdit { it.copy(title = v) } })
            FormDivider()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                FormLabel("Type")
                Spacer(Modifier.weight(1f))
                SegmentedPicker(
                    options = SubmissionMediaType.entries,
                    selected = fields.mediaType,
                    label = { it.label },
                    onSelect = { type -> onEdit { it.copy(mediaType = type) } },
                    modifier = Modifier.width(160.dp),
                )
            }
            FormDivider()
            // A hint for a changed title, so it starts blank: the release's year would be a wrong one.
            FormInputRow("Year", form.release.year ?: "e.g. 1999", fields.year, { v -> onEdit { it.copy(year = v.digits(4)) } }, numeric = true)
        }

        FormCard {
            SectionLabel("FORMAT")
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                FormLabel("Format")
                Spacer(Modifier.weight(1f))
                // Known formats only: a dispute names one (UNKNOWN is invalid_format).
                ValueMenu<MediaFormat?>(
                    selected = fields.format,
                    options = MediaFormat.entries,
                    name = { it?.displayName ?: "Choose" },
                    onSelect = { format -> onEdit { it.copy(format = format) } },
                    enabled = enabled,
                    clickLabel = "Change format",
                )
            }
            FormDivider()
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FormLabel("Also in the case")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    // The format menu's own order, as on iOS; the request sends them in tier order.
                    MediaFormat.entries.filter { it != fields.format }.forEach { format ->
                        TagChip(
                            format.displayName,
                            isSelected = format in fields.alsoIncludes,
                            onClick = {
                                onEdit {
                                    it.copy(alsoIncludes = if (format in it.alsoIncludes) it.alsoIncludes - format else it.alsoIncludes + format)
                                }
                            },
                            enabled = enabled && form.canPickAlsoIncludes,
                        )
                    }
                }
            }
        }

        FormCard {
            SectionLabel("EDITION")
            FormInputRow(
                "Name", "e.g. 25th Anniversary", fields.editionName,
                { v -> onEdit { it.copy(editionName = v.take(UnknownTitleForm.MAX_EDITION_NAME)) } },
                capitalization = KeyboardCapitalization.Words,
            )
            if (state.tags.isNotEmpty()) {
                FormDivider()
                EditionTagPicker(state.tags, fields.editionTags) { if (enabled) actions.onToggleTag(it) }
            }
            FormDivider()
            FormInputRow("Label", "e.g. Criterion Collection", fields.studioLabel, { if (enabled) actions.onStudioLabel(it) })
            if (state.labelSuggestions.isNotEmpty()) LabelSuggestions(state.labelSuggestions) { if (enabled) actions.onPickLabel(it) }
            FormDivider()
            FormInputRow(
                "Region", "e.g. A", fields.regionCode,
                { v -> onEdit { it.copy(regionCode = v.take(BarcodeDisputeForm.MAX_REGION_CODE)) } },
                capitalization = KeyboardCapitalization.Characters,
            )
            FormDivider()
            FormInputRow("Discs", "1", fields.discCount, { v -> onEdit { it.copy(discCount = v.digits(3)) } }, numeric = true)
            if (!form.isDiscCountValid) FieldNote("From 1 to ${UnknownTitleForm.MAX_DISC_COUNT}.", isProblem = true)
            FormDivider()
            Row(
                Modifier
                    .fillMaxWidth()
                    .toggleable(value = fields.outOfPrint, enabled = enabled, role = Role.Switch) { on -> onEdit { it.copy(outOfPrint = on) } },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FormLabel("Out of print")
                Spacer(Modifier.weight(1f))
                Switch(
                    checked = fields.outOfPrint,
                    onCheckedChange = null,
                    enabled = enabled,
                    colors = SwitchDefaults.colors(checkedTrackColor = FlykColors.Brass),
                )
            }
        }

        if (form.showsSeasons) {
            FormCard {
                SectionLabel("SEASONS")
                FormInputRow("Seasons in the case", "e.g. 1, 2 or 1-3", fields.seasons, { v -> onEdit { it.copy(seasons = v) } })
                if (!form.isSeasonsValid) FieldNote(SEASONS_PROBLEM, isProblem = true)
            }
        }

        Box(Modifier.fillMaxWidth().padding(top = 4.dp), contentAlignment = Alignment.Center) {
            DecoButton(onClick = actions.onSend, enabled = state.canSend) {
                if (state.isSending) CircularProgressIndicator(Modifier.size(14.dp), color = FlykColors.Ink, strokeWidth = 2.dp)
                Text(if (state.isSending) "Sending…" else "Send Report")
            }
        }
    }
}

/** The seasons field's note for text it can't read (agreed with iOS). */
internal const val SEASONS_PROBLEM = "Seasons are numbers from 0 to 200, like 1, 2 or 1-3."

// MARK: Previews

@Preview(device = "spec:width=360dp,height=1500dp")
@Composable
private fun DisputeFormPreview() {
    val release = DisputedRelease(
        upc = "012569593466", title = "Twin Peaks", mediaType = SubmissionMediaType.TV, year = "1990",
        format = MediaFormat.BLURAY, alsoIncludes = setOf(MediaFormat.DIGITAL),
        edition = com.flykpicks.android.model.EditionDTO(
            editionName = "The Entire Mystery", editionTags = listOf("BOX_SET"), studioLabel = null,
            regionCode = "A", discCount = 10, outOfPrint = null,
        ),
        seasons = listOf(1, 2),
    )
    val form = BarcodeDisputeForm.open(release).edit { it.copy(seasons = "1, 2, x", discCount = "0") }
    FlykPicksTheme {
        BarcodeDisputeFormContent(
            DisputeFormUi(
                form,
                error = "Nothing has changed. Change the details that are wrong, then send your report.",
                tags = listOf(EditionTagDTO("BOX_SET", "Box set", "PACKAGING"), EditionTagDTO("STEELBOOK", "Steelbook", "PACKAGING")),
                canSend = form.canSend,
            ),
            DisputeFormActions(),
        )
    }
}
