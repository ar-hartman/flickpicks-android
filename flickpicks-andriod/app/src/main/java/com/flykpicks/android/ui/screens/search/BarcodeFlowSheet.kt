package com.flykpicks.android.ui.screens.search

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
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
import com.flykpicks.android.model.MediaItemImpl
import com.flykpicks.android.model.enums.MediaFormat
import com.flykpicks.android.ui.components.AsyncPosterImage
import com.flykpicks.android.ui.components.BarcodeScannerView
import com.flykpicks.android.ui.components.DecoButton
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
 * while [BarcodeScanViewModel.isOpen]. [onOpenTitle] gets the title the user chose to open; the
 * sheet has closed by then. Back, or swiping the sheet away, closes it from any step, as on iOS.
 */
@Composable
fun BarcodeFlowSheet(viewModel: BarcodeScanViewModel, onOpenTitle: (MediaItemImpl) -> Unit) {
    if (!viewModel.isOpen) return
    val haptics = LocalHapticFeedback.current
    BarcodeSheet(onCamera = viewModel.phase.isCamera, onDismiss = viewModel::close) {
        BarcodeFlowContent(
            phase = viewModel.phase,
            form = viewModel.form,
            submissionError = viewModel.submissionError,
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
            onFormChange = viewModel::editForm,
            onSubmit = { viewModel.submit() },
            onBackToForm = viewModel::backToForm,
            onAccept = { viewModel.accept()?.let(onOpenTitle) },
        )
    }
}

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
    form: UnknownTitleForm,
    submissionError: String?,
    scanner: @Composable (showsGuide: Boolean) -> Unit,
    onClose: () -> Unit,
    onScanAgain: () -> Unit,
    onFormChange: ((UnknownTitleForm) -> UnknownTitleForm) -> Unit,
    onSubmit: () -> Unit,
    onBackToForm: () -> Unit,
    onAccept: () -> Unit,
) {
    when (phase) {
        BarcodeScanPhase.Scanning, is BarcodeScanPhase.Resolving ->
            CameraStep(isResolving = phase is BarcodeScanPhase.Resolving, scanner, onClose)
        is BarcodeScanPhase.Found -> TitleStep(
            barTitle = "Title Found",
            item = phase.item,
            showsOverview = false,
            accept = "View Details",
            reject = "Scan Again",
            onAccept = onAccept,
            onReject = onScanAgain,
            onScanAgain = onScanAgain,
        )
        is BarcodeScanPhase.Unknown -> UnknownTitleStep(phase.upc, form, submissionError, onFormChange, onSubmit, onScanAgain)
        BarcodeScanPhase.Submitting -> SubmittingStep()
        is BarcodeScanPhase.Confirming -> TitleStep(
            barTitle = "Is This Your Title?",
            item = phase.item,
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
private fun StepPage(
    title: String,
    onScanAgain: (() -> Unit)?,
    background: Color = FlykColors.GroupedBackground,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize().background(background)) {
        Box(Modifier.padding(horizontal = 8.dp)) {
            SheetTopBar(title, onScanAgain, enabled = true, cancelLabel = "Scan Again")
        }
        content()
    }
}

/** The title a barcode resolved to, or the one the form matched (iOS `FoundTitleView`, `ConfirmTitleView`). */
@Composable
private fun TitleStep(
    barTitle: String,
    item: MediaItemImpl,
    showsOverview: Boolean,
    accept: String,
    reject: String,
    onAccept: () -> Unit,
    onReject: () -> Unit,
    onScanAgain: () -> Unit,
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
                flyksId = item.flyksId,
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
            }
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

/** What's printed on a disc nobody has mapped yet (iOS `UnknownTitleFormView`). */
@Composable
private fun UnknownTitleStep(
    upc: String,
    form: UnknownTitleForm,
    submissionError: String?,
    onFormChange: ((UnknownTitleForm) -> UnknownTitleForm) -> Unit,
    onSubmit: () -> Unit,
    onScanAgain: () -> Unit,
) {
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
            submissionError?.let { SheetErrorCard(it) }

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
                    ValueMenu(
                        selected = form.format,
                        options = MediaFormat.entries,
                        name = { it.displayName },
                        onSelect = { format -> onFormChange { it.copy(format = format) } },
                        enabled = true,
                        clickLabel = "Change format",
                    )
                }
                FormDivider()
                FormInputRow("Edition", "e.g. Director’s Cut", form.edition, { v -> onFormChange { it.copy(edition = v) } })
                FormDivider()
                FormInputRow("Distributor", "e.g. Criterion Collection", form.distributor, { v -> onFormChange { it.copy(distributor = v) } })
            }

            Box(Modifier.fillMaxWidth().padding(top = 4.dp), contentAlignment = Alignment.Center) {
                DecoButton(onClick = onSubmit, enabled = form.canSubmit) { Text("Find Title") }
            }
        }
    }
}

private fun String.digits(max: Int) = filter(Char::isDigit).take(max)

@Composable
private fun FormCard(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().sheetCard().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
}

@Composable
private fun FormLabel(text: String) {
    Text(text, style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold), color = FlykColors.Ink)
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, style = FlykType.Caption.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp), color = FlykColors.Ink.copy(alpha = 0.45f))
}

@Composable
private fun FormDivider() {
    HorizontalDivider(Modifier.alpha(0.35f), thickness = 0.5.dp, color = FlykColors.GroupedSeparator)
}

/** A label, and a borderless field right-aligned beside it (iOS `inputRow`). */
@Composable
private fun FormInputRow(
    label: String,
    placeholder: String,
    value: String,
    onValueChange: (String) -> Unit,
    numeric: Boolean = false,
) {
    Row(Modifier.fillMaxWidth().heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
        FormLabel(label)
        Box(Modifier.weight(1f).padding(start = 16.dp), contentAlignment = Alignment.CenterEnd) {
            FormField(label, placeholder, value, onValueChange, numeric)
        }
    }
}

@Composable
private fun FormField(label: String, placeholder: String, value: String, onValueChange: (String) -> Unit, numeric: Boolean) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.widthIn(max = 200.dp).fillMaxWidth().semantics { contentDescription = label },
        singleLine = true,
        textStyle = FlykType.Subheadline.copy(color = FlykColors.Ink, textAlign = TextAlign.End),
        keyboardOptions = if (numeric) {
            KeyboardOptions(keyboardType = KeyboardType.Number)
        } else {
            KeyboardOptions(capitalization = KeyboardCapitalization.Words)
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
private val FormPlaceholderText = Color(0x4D3C3C43)

/** iOS's segmented control: a gray track with the choice on a white thumb. */
@Composable
private fun <T> SegmentedPicker(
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
private val SegmentTrack = Color(0x1F767680)

// MARK: Previews

@Composable
private fun PreviewFlow(phase: BarcodeScanPhase, form: UnknownTitleForm = UnknownTitleForm(), error: String? = null) {
    FlykPicksTheme {
        BarcodeFlowContent(
            phase = phase, form = form, submissionError = error,
            scanner = { Box(Modifier.fillMaxSize().background(Color.DarkGray)) },
            onClose = {}, onScanAgain = {}, onFormChange = {}, onSubmit = {}, onBackToForm = {}, onAccept = {},
        )
    }
}

@Preview(device = "spec:width=411dp,height=891dp")
@Composable
private fun ResolvingPreview() = PreviewFlow(BarcodeScanPhase.Resolving("012345678905"))

@Preview(device = "spec:width=411dp,height=891dp")
@Composable
private fun FoundPreview() = PreviewFlow(BarcodeScanPhase.Found(PreviewMediaItems.first()))

@Preview(device = "spec:width=360dp,height=800dp")
@Composable
private fun UnknownPreview() = PreviewFlow(
    BarcodeScanPhase.Unknown("012345678905"),
    UnknownTitleForm(title = "Heat", mediaType = SubmissionMediaType.TV, year = "1995"),
    error = "No TMDB match found. Try adjusting the title or year and searching again.",
)

@Preview(device = "spec:width=411dp,height=891dp")
@Composable
private fun ConfirmingPreview() = PreviewFlow(BarcodeScanPhase.Confirming(PreviewMediaItems.first()))
