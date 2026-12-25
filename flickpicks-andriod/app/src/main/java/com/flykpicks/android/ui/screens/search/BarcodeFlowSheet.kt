package com.flykpicks.android.ui.screens.search

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flykpicks.android.api.endpoints.EditionTagDTO
import com.flykpicks.android.model.EditionDTO
import com.flykpicks.android.model.EditionTagGroup
import com.flykpicks.android.model.MediaItemImpl
import com.flykpicks.android.model.enums.MediaFormat
import com.flykpicks.android.model.summary
import com.flykpicks.android.ui.components.AsyncPosterImage
import com.flykpicks.android.ui.components.BarcodeScannerView
import com.flykpicks.android.ui.components.DecoButton
import com.flykpicks.android.ui.components.DisputeSection
import com.flykpicks.android.ui.components.PreviewMediaItems
import com.flykpicks.android.ui.components.SheetErrorCard
import com.flykpicks.android.ui.components.SheetTopBar
import com.flykpicks.android.ui.components.ValueMenu
import com.flykpicks.android.ui.components.sheetCard
import com.flykpicks.android.ui.theme.FlykColors
import com.flykpicks.android.ui.theme.FlykPicksTheme
import com.flykpicks.android.ui.theme.FlykShapes
import com.flykpicks.android.ui.theme.FlykType
import com.flykpicks.android.ui.theme.SerifFamily

/**
 * Scanning a disc (blueprint §14, iOS `BarcodeFlowView`), in a full-height sheet over Discover
 * while [BarcodeScanViewModel.isOpen], or over a title whose scan's add found its barcode gone
 * (CLI-62). [onOpenTitle] gets the title the user chose to open, with the scan its add sends; the
 * sheet has closed by then. Back, or swiping the sheet away, closes it from any step, as on iOS.
 */
@Composable
fun BarcodeFlowSheet(viewModel: BarcodeScanViewModel, onOpenTitle: (AcceptedScan) -> Unit) {
    if (!viewModel.isOpen) return
    val haptics = LocalHapticFeedback.current
    val photoActions = rememberDiscPhotoActions(onPhoto = viewModel::attachPhoto, onUnavailable = viewModel::photoUnavailable)
    BarcodeSheet(onCamera = viewModel.phase.isCamera, onDismiss = viewModel::close) {
        BarcodeFlowContent(
            phase = viewModel.phase,
            submission = SubmissionFormUi(
                form = viewModel.form,
                error = viewModel.submissionError,
                tags = viewModel.tags,
                labelSuggestions = viewModel.labelSuggestions,
                photosRequired = viewModel.photosRequired,
                photos = viewModel.photos.mapValues { (_, photo) -> photo.thumbnail?.asImageBitmap() },
                preparingPhoto = viewModel.preparingPhoto,
                photoError = viewModel.photoError,
                backPhotoCheck = viewModel.backPhotoCheck,
                canSubmit = viewModel.canSubmit,
            ),
            tagLabels = viewModel.tagLabels,
            scanner = { showsGuide ->
                BarcodeScannerView(
                    onBarcodeDetected = {
                        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                        viewModel.onBarcodeScanned(it)
                    },
                    showsGuide = showsGuide,
                )
            },
            onClose = viewModel::close,
            onScanAgain = viewModel::scanAgain,
            formActions = SubmissionFormActions(
                onFormChange = viewModel::editForm,
                onEditionName = viewModel::setEditionName,
                onToggleTag = viewModel::toggleTag,
                onStudioLabel = { viewModel.setStudioLabel(it) },
                onPickLabel = viewModel::pickLabel,
                onTakePhoto = photoActions.take,
                onChoosePhoto = photoActions.choose,
                onRemovePhoto = viewModel::removePhoto,
                onSubmit = { viewModel.submit() },
            ),
            onBackToForm = viewModel::backToForm,
            onAccept = { viewModel.accept()?.let(onOpenTitle) },
            dispute = DisputeStepUi(
                form = viewModel.dispute.ui(),
                isPreparing = viewModel.preparingDispute,
                actions = viewModel.dispute.actions(onSend = { viewModel.sendDispute() }),
                onStart = { viewModel.startDispute() },
                onCancel = viewModel::cancelDispute,
            ),
        )
    }
}

/** The dispute link on the scan result, and the form it opens (DEC-32, CLI-60). */
internal class DisputeStepUi(
    /** Null while the form is closed. */
    val form: DisputeFormUi? = null,
    val isPreparing: Boolean = false,
    val actions: DisputeFormActions = DisputeFormActions(),
    val onStart: () -> Unit = {},
    val onCancel: () -> Unit = {},
)

/** What the unknown-title step shows, besides the barcode. */
@Immutable
internal data class SubmissionFormUi(
    val form: UnknownTitleForm = UnknownTitleForm(),
    val error: String? = null,
    val tags: List<EditionTagDTO> = emptyList(),
    val labelSuggestions: List<String> = emptyList(),
    val photosRequired: Boolean = false,
    /** Each photo taken, as its thumbnail (null when none could be drawn). */
    val photos: Map<DiscPhotoKind, ImageBitmap?> = emptyMap(),
    val preparingPhoto: DiscPhotoKind? = null,
    val photoError: String? = null,
    val backPhotoCheck: BackPhotoCheck? = null,
    val canSubmit: Boolean = false,
)

/** What the unknown-title step can do. */
internal class SubmissionFormActions(
    val onFormChange: ((UnknownTitleForm) -> UnknownTitleForm) -> Unit = {},
    val onEditionName: (String) -> Unit = {},
    val onToggleTag: (String) -> Unit = {},
    val onStudioLabel: (String) -> Unit = {},
    val onPickLabel: (String) -> Unit = {},
    val onTakePhoto: (DiscPhotoKind) -> Unit = {},
    val onChoosePhoto: (DiscPhotoKind) -> Unit = {},
    val onRemovePhoto: (DiscPhotoKind) -> Unit = {},
    val onSubmit: () -> Unit = {},
)

private val BarcodeScanPhase.isCamera: Boolean
    get() = this is BarcodeScanPhase.Scanning || this is BarcodeScanPhase.Resolving

/** Black and handle-less behind the camera; the other steps are grouped pages like the app's other sheets. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BarcodeSheet(onCamera: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = if (onCamera) Color.Black else FlykColors.GroupedBackground,
        dragHandle = if (onCamera) null else ({ BottomSheetDefaults.DragHandle() }),
        content = content,
    )
}

/**
 * One step of the scan. [scanner] draws the camera, told whether to show its aiming guide; it
 * stays composed from scanning to the lookup, so the camera isn't restarted.
 */
@Composable
internal fun BarcodeFlowContent(
    phase: BarcodeScanPhase,
    submission: SubmissionFormUi,
    tagLabels: Map<String, String>,
    scanner: @Composable (showsGuide: Boolean) -> Unit,
    onClose: () -> Unit,
    onScanAgain: () -> Unit,
    formActions: SubmissionFormActions,
    onBackToForm: () -> Unit,
    onAccept: () -> Unit,
    dispute: DisputeStepUi = DisputeStepUi(),
) {
    when (phase) {
        BarcodeScanPhase.Scanning, is BarcodeScanPhase.Resolving ->
            CameraStep(isResolving = phase is BarcodeScanPhase.Resolving, scanner, onClose)
        is BarcodeScanPhase.Found -> TitleStep(
            barTitle = "Title Found",
            item = phase.item,
            // Left out while nobody has named the format (DEC-09).
            formats = phase.format?.let { caseFormatsText(it.displayName, phase.alsoIncludes) },
            edition = phase.edition?.summary(tagLabels),
            showsOverview = false,
            accept = "View Details",
            reject = "Scan Again",
            onAccept = onAccept,
            onReject = onScanAgain,
            onScanAgain = onScanAgain,
            details = { DisputeSection(phase.yourDispute, dispute.isPreparing, dispute.onStart, Modifier.padding(top = 12.dp)) },
        )
        is BarcodeScanPhase.Disputing -> StepPage("Report a Problem", onScanAgain = dispute.onCancel, cancelLabel = "Cancel") {
            dispute.form?.let { BarcodeDisputeFormContent(it, dispute.actions) }
        }
        is BarcodeScanPhase.Unknown -> UnknownTitleStep(phase.upc, submission, formActions, onScanAgain)
        BarcodeScanPhase.Submitting -> SubmittingStep()
        is BarcodeScanPhase.Confirming -> TitleStep(
            barTitle = "Is This Your Title?",
            item = phase.item,
            edition = null,
            showsOverview = true,
            accept = "That’s It",
            reject = "No, Try Again",
            onAccept = onAccept,
            onReject = onBackToForm,
            onScanAgain = onScanAgain,
        )
    }
}

@Composable
private fun CameraStep(isResolving: Boolean, scanner: @Composable (Boolean) -> Unit, onClose: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        scanner(!isResolving)
        if (isResolving) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    CircularProgressIndicator(Modifier.size(34.dp), color = Color.White, strokeWidth = 3.dp)
                    Text("Looking up barcode…", style = FlykType.Subheadline.copy(fontWeight = FontWeight.Medium), color = Color.White)
                }
            }
        }
        IconButton(onClick = onClose, modifier = Modifier.padding(8.dp)) {
            Icon(
                Icons.Filled.Cancel,
                contentDescription = "Close",
                tint = Color.White,
                modifier = Modifier
                    .size(32.dp)
                    .dropShadow(RoundedCornerShape(50), Shadow(radius = 4.dp, color = Color.Black.copy(alpha = 0.5f))),
            )
        }
    }
}

/** A grouped page under a bar with "Scan Again" (iOS's cancellation toolbar item) and [title]. */
@Composable
internal fun StepPage(
    title: String,
    onScanAgain: (() -> Unit)?,
    background: Color = FlykColors.GroupedBackground,
    cancelLabel: String = "Scan Again",
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize().background(background)) {
        Box(Modifier.padding(horizontal = 8.dp)) {
            SheetTopBar(title, onScanAgain, enabled = true, cancelLabel = cancelLabel)
        }
        content()
    }
}

/** The title a barcode resolved to, or the one the form matched (iOS `FoundTitleView`, `ConfirmTitleView`). */
@Composable
private fun TitleStep(
    barTitle: String,
    item: MediaItemImpl,
    /** The release's edition as one line, for a scanned title (DEC-45). */
    edition: String?,
    showsOverview: Boolean,
    accept: String,
    reject: String,
    onAccept: () -> Unit,
    onReject: () -> Unit,
    onScanAgain: () -> Unit,
    /** The release's formats, e.g. "4K UHD + Blu-Ray", for a scanned title. */
    formats: String? = null,
    /** Under the details: the dispute link, for a scanned title. */
    details: (@Composable () -> Unit)? = null,
) {
    StepPage(barTitle, onScanAgain) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 24.dp)
                .padding(top = 32.dp, bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AsyncPosterImage(
                posterUrl = item.posterUrl,
                modifier = Modifier
                    .size(width = 120.dp, height = 178.dp)
                    .dropShadow(FlykShapes.small, Shadow(radius = 8.dp, color = Color.Black.copy(alpha = 0.15f), offset = DpOffset(0.dp, 4.dp)))
                    .clip(FlykShapes.small),
            )
            Spacer(Modifier.size(20.dp))
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    item.title,
                    style = FlykType.Title2.copy(fontFamily = SerifFamily, fontWeight = FontWeight.Bold),
                    color = FlykColors.Ink,
                    textAlign = TextAlign.Center,
                )
                Text(item.releaseDate.take(4), style = FlykType.Subheadline.copy(fontWeight = FontWeight.Medium), color = FlykColors.Brass)
                Text(item.genre, style = FlykType.Subheadline, color = FlykColors.Ink.copy(alpha = 0.6f), textAlign = TextAlign.Center)
                formats?.let {
                    Text(it, style = FlykType.Footnote.copy(fontWeight = FontWeight.SemiBold), color = FlykColors.Ink.copy(alpha = 0.7f), textAlign = TextAlign.Center)
                }
                edition?.let {
                    Text(it, style = FlykType.Footnote.copy(fontWeight = FontWeight.Medium), color = FlykColors.Ink.copy(alpha = 0.7f), textAlign = TextAlign.Center)
                }
            }
            details?.invoke()
            if (showsOverview && item.overview.isNotEmpty()) {
                Spacer(Modifier.size(20.dp))
                Text(
                    item.overview,
                    style = FlykType.Body,
                    color = FlykColors.Ink.copy(alpha = 0.85f),
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.size(28.dp))
            DecoButton(onClick = onAccept) { Text(accept) }
            TextButton(onClick = onReject, modifier = Modifier.padding(top = 4.dp)) {
                Text(reject, style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold), color = FlykColors.Ink.copy(alpha = 0.6f))
            }
        }
    }
}

/** "Searching TMDB…" while the server matches the form (iOS's submitting step, on the canvas). */
@Composable
private fun SubmittingStep() {
    StepPage("Finding Title", onScanAgain = null, background = FlykColors.Canvas) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                CircularProgressIndicator(Modifier.size(36.dp), color = FlykColors.Brass, strokeWidth = 3.dp)
                Text("Searching TMDB…", style = FlykType.Subheadline, color = FlykColors.Ink.copy(alpha = 0.6f))
            }
        }
    }
}

/** What’s printed on a disc nobody has mapped yet, and photos of its case (iOS `UnknownTitleFormView`, DEC-45). */
@Composable
private fun UnknownTitleStep(
    upc: String,
    state: SubmissionFormUi,
    actions: SubmissionFormActions,
    onScanAgain: () -> Unit,
) {
    val form = state.form
    val onFormChange = actions.onFormChange
    StepPage("Tell Us About This Title", onScanAgain) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            state.error?.let { SheetErrorCard(it) }

            Row(Modifier.fillMaxWidth().sheetCard().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                FormLabel("UPC")
                Spacer(Modifier.weight(1f))
                Text(upc, style = FlykType.Subheadline.copy(fontFamily = FontFamily.Monospace), color = FlykColors.Ink.copy(alpha = 0.45f))
            }

            FormCard {
                FormInputRow("Title", "e.g. The Matrix", form.title, { v -> onFormChange { it.copy(title = v) } })
                FormDivider()
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    FormLabel("Type")
                    Spacer(Modifier.weight(1f))
                    SegmentedPicker(
                        options = SubmissionMediaType.entries,
                        selected = form.mediaType,
                        label = { it.label },
                        onSelect = { type -> onFormChange { it.copy(mediaType = type) } },
                        modifier = Modifier.width(160.dp),
                    )
                }
            }

            FormCard {
                SectionLabel("DISAMBIGUATION")
                FormInputRow("Year", "e.g. 1999", form.year, { v -> onFormChange { it.copy(year = v.digits(4)) } }, numeric = true)
                if (form.mediaType == SubmissionMediaType.TV) {
                    FormDivider()
                    FormInputRow("Season", "e.g. 2", form.season, { v -> onFormChange { it.copy(season = v.digits(3)) } }, numeric = true)
                }
            }

            FormCard {
                SectionLabel("PHYSICAL DETAILS")
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    FormLabel("Format")
                    Spacer(Modifier.weight(1f))
                    // Nothing preselected, and "Not sure" last (DEC-09, as iOS CLI-27 lists it).
                    ValueMenu<MediaFormat?>(
                        selected = form.format,
                        options = MediaFormat.menu,
                        name = { it?.displayName ?: "Choose" },
                        onSelect = { format -> format?.let { f -> onFormChange { it.withFormat(f) } } },
                        enabled = true,
                        clickLabel = "Change format",
                        dividerBefore = MediaFormat.UNKNOWN,
                    )
                }
                // The first submitter's answer becomes the release's (DEC-34).
                CaseFormatsQuestion(form.format, form.case, { answer -> onFormChange { it.copy(case = answer) } }, enabled = true)
                FormDivider()
                FormInputRow("Discs", "1", form.discCount, { v -> onFormChange { it.copy(discCount = v.digits(3)) } }, numeric = true)
                if (!form.isDiscCountValid) FieldNote("From 1 to ${UnknownTitleForm.MAX_DISC_COUNT}.", isProblem = true)
            }

            FormCard {
                SectionLabel("EDITION")
                FormInputRow("Name", "e.g. 25th Anniversary", form.editionName, actions.onEditionName, capitalization = KeyboardCapitalization.Words)
                if (state.tags.isNotEmpty()) {
                    FormDivider()
                    EditionTagPicker(state.tags, form.editionTags, actions.onToggleTag)
                }
                FormDivider()
                FormInputRow("Label", "e.g. Criterion Collection", form.studioLabel, actions.onStudioLabel, capitalization = KeyboardCapitalization.Words)
                if (state.labelSuggestions.isNotEmpty()) LabelSuggestions(state.labelSuggestions, actions.onPickLabel)
            }

            if (state.photosRequired) PhotosCard(form, state, actions)

            Box(Modifier.fillMaxWidth().padding(top = 4.dp), contentAlignment = Alignment.Center) {
                DecoButton(onClick = actions.onSubmit, enabled = state.canSubmit) { Text("Find Title") }
            }
        }
    }
}

/** The tags, grouped as EP-093 groups them; the edition name pre-picks the ones it suggests. */
@Composable
internal fun EditionTagPicker(tags: List<EditionTagDTO>, selected: Set<String>, onToggle: (String) -> Unit) {
    val grouped = tags.groupBy { EditionTagGroup.of(it.group) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        FormLabel("Tags")
        // Known groups in their order, then any group this build doesn't name, as one.
        (EditionTagGroup.entries.map { it to grouped[it].orEmpty() } + (null to grouped[null].orEmpty()))
            .filter { (_, inGroup) -> inGroup.isNotEmpty() }
            .forEach { (group, inGroup) ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(group?.title ?: "Other", style = FlykType.Caption, color = FlykColors.InkMuted)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        inGroup.forEach { tag -> TagChip(tag.label, tag.tag in selected) { onToggle(tag.tag) } }
                    }
                }
            }
    }
}

@Composable
internal fun TagChip(label: String, isSelected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Text(
        label,
        modifier = Modifier
            .alpha(if (enabled) 1f else 0.4f)
            .clip(shape)
            .background(if (isSelected) FlykColors.Brass.copy(alpha = 0.18f) else SegmentTrack)
            .border(1.dp, if (isSelected) FlykColors.Brass else Color.Transparent, shape)
            .toggleable(value = isSelected, enabled = enabled, role = Role.Checkbox, onValueChange = { onClick() })
            .padding(horizontal = 12.dp, vertical = 6.dp),
        style = FlykType.Footnote.copy(fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium),
        color = FlykColors.Ink,
    )
}

/** Approved labels for what's typed (EP-092). Tapping one fills the field; typed text is sent otherwise. */
@Composable
internal fun LabelSuggestions(names: List<String>, onPick: (String) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        names.forEach { name ->
            Text(
                name,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button, onClickLabel = "Use this label") { onPick(name) }
                    .padding(vertical = 8.dp),
                style = FlykType.Subheadline,
                color = FlykColors.Brass,
                textAlign = TextAlign.End,
            )
        }
    }
}

/** The case's front and back, and its discs when there's more than one (DEC-45). */
@Composable
private fun PhotosCard(form: UnknownTitleForm, state: SubmissionFormUi, actions: SubmissionFormActions) {
    FormCard {
        SectionLabel("PHOTOS")
        Text(
            "This disc is new to us. Photos of the case let our team check its details; only they see them.",
            style = FlykType.Footnote,
            color = FlykColors.InkMuted,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            form.requiredPhotos.forEach { kind ->
                PhotoSlot(
                    kind = kind,
                    taken = kind in state.photos,
                    thumbnail = state.photos[kind],
                    isPreparing = state.preparingPhoto == kind,
                    enabled = state.preparingPhoto == null,
                    actions = actions,
                )
            }
        }
        if (form.needsDiscsPhoto) FieldNote("With more than one disc, add a photo of the case open with every disc in it.")
        BackPhotoNote(state.backPhotoCheck)
        state.photoError?.let { FieldNote(it, isProblem = true) }
    }
}

/** What the back photo showed, when it isn't the scanned barcode (a warning only, CLI-29). */
@Composable
internal fun BackPhotoNote(check: BackPhotoCheck?) {
    when (check) {
        BackPhotoCheck.NOT_FOUND -> FieldNote("We couldn’t read a barcode in the back photo. If it’s blurry or has glare, retake it.", isProblem = true)
        BackPhotoCheck.MISMATCH -> FieldNote("The barcode in the back photo isn’t the one you scanned. Check it’s this disc’s case.", isProblem = true)
        BackPhotoCheck.MATCH, null -> Unit
    }
}

/** One photo: empty, being prepared, or taken. Tapping it offers the camera or the photo library. */
@Composable
private fun PhotoSlot(
    kind: DiscPhotoKind,
    taken: Boolean,
    thumbnail: ImageBitmap?,
    isPreparing: Boolean,
    enabled: Boolean,
    actions: SubmissionFormActions,
) = PhotoSlot(kind, taken, thumbnail, isPreparing, enabled, actions.onTakePhoto, actions.onChoosePhoto, actions.onRemovePhoto)

/** One photo, as the disc form and the scan's fill-in add show it (CLI-62). */
@Composable
internal fun PhotoSlot(
    kind: DiscPhotoKind,
    taken: Boolean,
    thumbnail: ImageBitmap?,
    isPreparing: Boolean,
    enabled: Boolean,
    onTake: (DiscPhotoKind) -> Unit,
    onChoose: (DiscPhotoKind) -> Unit,
    onRemove: (DiscPhotoKind) -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box {
            Box(
                Modifier
                    .size(width = 84.dp, height = 112.dp)
                    .clip(shape)
                    .background(SegmentTrack)
                    .border(1.dp, if (taken) Color.Transparent else FlykColors.Brass.copy(alpha = 0.6f), shape)
                    .clickable(
                        enabled = enabled,
                        role = Role.Button,
                        onClickLabel = if (taken) "Change the ${kind.title.lowercase()} photo" else "Add the ${kind.title.lowercase()} photo",
                    ) { menuOpen = true },
                contentAlignment = Alignment.Center,
            ) {
                when {
                    isPreparing -> CircularProgressIndicator(Modifier.size(24.dp), color = FlykColors.Brass, strokeWidth = 2.dp)
                    thumbnail != null -> Image(thumbnail, contentDescription = "${kind.title} photo", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    taken -> Icon(Icons.Filled.CheckCircle, contentDescription = "${kind.title} photo added", tint = FlykColors.Jade)
                    else -> Icon(Icons.Filled.AddAPhoto, contentDescription = null, tint = FlykColors.Brass)
                }
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(text = { Text(if (taken) "Retake Photo" else "Take Photo") }, onClick = {
                    menuOpen = false
                    onTake(kind)
                })
                DropdownMenuItem(text = { Text("Choose from Photos") }, onClick = {
                    menuOpen = false
                    onChoose(kind)
                })
                if (taken) {
                    DropdownMenuItem(text = { Text("Remove", color = FlykColors.DangerRed) }, onClick = {
                        menuOpen = false
                        onRemove(kind)
                    })
                }
            }
        }
        Text(kind.title, style = FlykType.Caption.copy(fontWeight = FontWeight.SemiBold), color = FlykColors.Ink)
    }
}

@Composable
internal fun FieldNote(text: String, isProblem: Boolean = false) {
    Text(text, style = FlykType.Footnote, color = if (isProblem) FlykColors.DangerRed else FlykColors.InkMuted)
}

internal fun String.digits(max: Int) = filter(Char::isDigit).take(max)

@Composable
internal fun FormCard(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().sheetCard().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
}

@Composable
internal fun FormLabel(text: String) {
    Text(text, style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold), color = FlykColors.Ink)
}

@Composable
internal fun SectionLabel(text: String) {
    Text(text, style = FlykType.Caption.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp), color = FlykColors.Ink.copy(alpha = 0.45f))
}

@Composable
internal fun FormDivider() {
    HorizontalDivider(Modifier.alpha(0.35f), thickness = 0.5.dp, color = FlykColors.GroupedSeparator)
}

/** A label, and a borderless field right-aligned beside it (iOS `inputRow`). */
@Composable
internal fun FormInputRow(
    label: String,
    placeholder: String,
    value: String,
    onValueChange: (String) -> Unit,
    numeric: Boolean = false,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.Words,
) {
    Row(Modifier.fillMaxWidth().heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
        FormLabel(label)
        Box(Modifier.weight(1f).padding(start = 16.dp), contentAlignment = Alignment.CenterEnd) {
            FormField(label, placeholder, value, onValueChange, numeric, capitalization)
        }
    }
}

@Composable
internal fun FormField(
    label: String,
    placeholder: String,
    value: String,
    onValueChange: (String) -> Unit,
    numeric: Boolean,
    capitalization: KeyboardCapitalization,
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.widthIn(max = 200.dp).fillMaxWidth().semantics { contentDescription = label },
        singleLine = true,
        textStyle = FlykType.Subheadline.copy(color = FlykColors.Ink, textAlign = TextAlign.End),
        keyboardOptions = if (numeric) {
            KeyboardOptions(keyboardType = KeyboardType.Number)
        } else {
            KeyboardOptions(capitalization = capitalization)
        },
        cursorBrush = SolidColor(FlykColors.Brass),
        decorationBox = { field ->
            Box(contentAlignment = Alignment.CenterEnd) {
                if (value.isEmpty()) Text(placeholder, style = FlykType.Subheadline, color = FormPlaceholderText, maxLines = 1)
                field()
            }
        },
    )
}

// iOS placeholderText, light mode.
internal val FormPlaceholderText = Color(0x4D3C3C43)

/** iOS's segmented control: a gray track with the choice on a white thumb. */
@Composable
internal fun <T> SegmentedPicker(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val track = RoundedCornerShape(9.dp)
    val thumb = RoundedCornerShape(7.dp)
    Row(
        modifier
            .clip(track)
            .background(SegmentTrack)
            .padding(2.dp)
            .selectableGroup(),
    ) {
        options.forEach { option ->
            val isSelected = option == selected
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 28.dp)
                    .then(
                        if (isSelected) {
                            Modifier
                                .dropShadow(thumb, Shadow(radius = 4.dp, color = Color.Black.copy(alpha = 0.12f), offset = DpOffset(0.dp, 2.dp)))
                                .clip(thumb)
                                .background(Color.White)
                                .border(0.5.dp, Color.Black.copy(alpha = 0.04f), thumb)
                        } else {
                            Modifier.clip(thumb)
                        },
                    )
                    .selectable(selected = isSelected, role = Role.RadioButton, onClick = { onSelect(option) }),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label(option),
                    style = FlykType.Footnote.copy(fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium),
                    color = FlykColors.Ink,
                    maxLines = 1,
                )
            }
        }
    }
}

// iOS tertiarySystemFill, light mode.
internal val SegmentTrack = Color(0x1F767680)

// MARK: Previews

@Composable
private fun PreviewFlow(phase: BarcodeScanPhase, submission: SubmissionFormUi = SubmissionFormUi()) {
    FlykPicksTheme {
        BarcodeFlowContent(
            phase = phase, submission = submission, tagLabels = PreviewTags.associate { it.tag to it.label },
            scanner = { Box(Modifier.fillMaxSize().background(Color.DarkGray)) },
            onClose = {}, onScanAgain = {}, formActions = SubmissionFormActions(), onBackToForm = {}, onAccept = {},
        )
    }
}

private val PreviewTags = listOf(
    EditionTagDTO("STEELBOOK", "Steelbook", "PACKAGING"),
    EditionTagDTO("SLIPCOVER", "Slipcover", "PACKAGING"),
    EditionTagDTO("DIRECTORS_CUT", "Director's cut", "CUT"),
    EditionTagDTO("LIMITED_EDITION", "Limited edition", "RELEASE"),
    EditionTagDTO("ANNIVERSARY_EDITION", "Anniversary edition", "RELEASE"),
)

@Preview(device = "spec:width=411dp,height=891dp")
@Composable
private fun ResolvingPreview() = PreviewFlow(BarcodeScanPhase.Resolving("012345678905"))

@Preview(device = "spec:width=411dp,height=891dp")
@Composable
private fun FoundPreview() = PreviewFlow(
    BarcodeScanPhase.Found(
        PreviewMediaItems.first(),
        EditionDTO(editionName = "25th Anniversary Edition", editionTags = listOf("STEELBOOK"), studioLabel = "Arrow Video", regionCode = null, discCount = 2, outOfPrint = null),
    ),
)

@Preview(device = "spec:width=360dp,height=1400dp")
@Composable
private fun UnknownPreview() = PreviewFlow(
    BarcodeScanPhase.Unknown("012345678905"),
    SubmissionFormUi(
        form = UnknownTitleForm(title = "Heat", year = "1995", editionName = "Limited Steelbook", editionTags = setOf("STEELBOOK", "LIMITED_EDITION"), studioLabel = "Arr", discCount = "2"),
        error = "No TMDB match found. Try adjusting the title or year and searching again.",
        tags = PreviewTags,
        labelSuggestions = listOf("Arrow Video", "Arrow Academy"),
        photosRequired = true,
        photos = mapOf(DiscPhotoKind.FRONT to null),
        preparingPhoto = DiscPhotoKind.BACK,
        backPhotoCheck = null,
        canSubmit = false,
    ),
)

@Preview(device = "spec:width=411dp,height=891dp")
@Composable
private fun ConfirmingPreview() = PreviewFlow(BarcodeScanPhase.Confirming(PreviewMediaItems.first()))
