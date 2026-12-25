package com.flykpicks.android.ui.screens.search

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.flykpicks.android.api.endpoints.BarcodeSubmission
import com.flykpicks.android.api.endpoints.EditionTagDTO
import com.flykpicks.android.api.userFacingMessage
import com.flykpicks.android.image.BackPhotoBarcodeReader
import com.flykpicks.android.image.DiscPhoto
import com.flykpicks.android.image.DiscPhotoEncoder
import com.flykpicks.android.model.BarcodeDisputeDTO
import com.flykpicks.android.model.BarcodeScan
import com.flykpicks.android.model.EditionDTO
import com.flykpicks.android.model.MediaItemImpl
import com.flykpicks.android.model.enums.MediaFormat
import com.flykpicks.android.model.suggestedEditionTags
import com.flykpicks.android.service.BarcodeService
import com.flykpicks.android.service.BarcodeServiceError
import com.flykpicks.android.service.EditionService
import com.flykpicks.android.service.LibraryAddError
import com.flykpicks.android.service.SubmissionPhotos
import com.flykpicks.android.store.EditionTagStore
import com.flykpicks.android.store.GenreStore
import com.flykpicks.android.store.LibraryStore
import com.flykpicks.android.store.SearchStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The title the user chose to open from a scan, and the scan its add sends (CLI-62). */
data class AcceptedScan(val item: MediaItemImpl, val scan: BarcodeScan)

/** Where a scan has got to (iOS `BarcodeScanStore.Phase`). */
sealed interface BarcodeScanPhase {
    /** The camera is looking for a barcode. */
    data object Scanning : BarcodeScanPhase

    /** A barcode was read and is being looked up. The camera stays up behind a spinner. */
    data class Resolving(val upc: String) : BarcodeScanPhase

    /**
     * The barcode is a catalog title, released in [edition] (DEC-45) on [format] and
     * [alsoIncludes]. [yourDispute] is the user's open report of the release (LIB-09).
     */
    data class Found(
        val item: MediaItemImpl,
        val edition: EditionDTO? = null,
        /** Null when the release's format is `UNKNOWN`: nobody has named one. */
        val format: MediaFormat? = null,
        val alsoIncludes: List<MediaFormat> = emptyList(),
        val yourDispute: BarcodeDisputeDTO? = null,
    ) : BarcodeScanPhase

    /** The user is reporting a problem with [found]'s details (DEC-32); the form is [BarcodeScanViewModel.dispute]. */
    data class Disputing(val found: Found) : BarcodeScanPhase

    /** No title is mapped to the barcode (or the lookup failed): the user describes the disc. */
    data class Unknown(val upc: String) : BarcodeScanPhase

    /** The server is matching the description to a title. */
    data object Submitting : BarcodeScanPhase

    /** The title the description matched, for the user to accept or reject. */
    data class Confirming(val item: MediaItemImpl) : BarcodeScanPhase
}

/** The unknown-title form's "Type" (iOS `FormMediaType`). */
enum class SubmissionMediaType(val raw: String, val label: String) {
    MOVIE("movie", "Movie"),
    TV("tv", "TV Show"),
}

/** The photos a submission carries (DEC-45), by their multipart part. */
enum class DiscPhotoKind(val part: String, val title: String) {
    FRONT("front", "Front"),
    BACK("back", "Back"),

    /** Only for more than one disc: the case open, with every disc in it. */
    DISCS("discs", "Discs"),
}

/** What the back photo showed, read on the device before it's sent (CLI-29's optional check). */
enum class BackPhotoCheck {
    MATCH,

    /** No barcode could be read: often glare or blur. */
    NOT_FOUND,

    /** A barcode was read, but not the one scanned. */
    MISMATCH,
}

/** What the user has typed about a disc nobody has mapped yet (iOS `UnknownTitleFormView`'s fields). */
data class UnknownTitleForm(
    val title: String = "",
    val mediaType: SubmissionMediaType = SubmissionMediaType.MOVIE,
    /** Digits only. */
    val year: String = "",
    /** Digits only; sent for a series alone. */
    val season: String = "",
    /**
     * Nothing is preselected (DEC-09, CLI-57): null until picked, and left out of the submission
     * then, as on iOS. "Not sure" is sent as `UNKNOWN`.
     */
    val format: MediaFormat? = null,
    /** "Anything else in the case?" for [format] (DEC-34, LIB-11). */
    val case: CaseAnswer = CaseAnswer(),
    /** As printed on the case. */
    val editionName: String = "",
    /** `EditionTag` names, in the order they were picked. */
    val editionTags: Set<String> = emptySet(),
    /**
     * Tags the user has picked or cleared by hand. The edition name's suggestions leave these
     * alone, so a tag the user removed doesn't come back as they keep typing.
     */
    val touchedTags: Set<String> = emptySet(),
    val studioLabel: String = "",
    /** Digits only; blank leaves it out. */
    val discCount: String = "",
) {
    /** Blank, or 1 to 999 (`invalid_disc_count`). */
    val isDiscCountValid: Boolean get() = discCount.isEmpty() || discCount.toIntOrNull() in 1..MAX_DISC_COUNT

    /** More than one disc needs a photo of them all (DEC-45). */
    val needsDiscsPhoto: Boolean get() = (discCount.toIntOrNull() ?: 1) > 1

    /** A "Yes" with no other format picked holds it, as in the add sheet. */
    val canSubmit: Boolean get() = title.isNotBlank() && isDiscCountValid && case.isComplete

    /** A new format keeps the case's answer, less the format itself. */
    fun withFormat(format: MediaFormat): UnknownTitleForm = copy(format = format, case = case.withMain(format))

    /** The photos this form needs. */
    val requiredPhotos: List<DiscPhotoKind>
        get() = if (needsDiscsPhoto) DiscPhotoKind.entries else listOf(DiscPhotoKind.FRONT, DiscPhotoKind.BACK)

    /**
     * The release [submission] leaves on file, for the add that follows "That's It" (as iOS's
     * `submittedScan`): a known format and its case are the copy's, the whole case in tier
     * order with the highest first, as the server keeps it (DEC-34). None picked, or "Not sure",
     * lets the add name one.
     */
    fun scan(upc: String): BarcodeScan {
        val main = format?.takeIf { it.isKnown } ?: return BarcodeScan(upc, MediaFormat.UNKNOWN)
        val all = inTierOrder(case.alsoIncludes(main) + main)
        return BarcodeScan(upc, all.first(), all.drop(1))
    }

    fun submission(upc: String) = BarcodeSubmission(
        upc = upc,
        title = title.trim(),
        mediaType = mediaType.raw,
        year = year.toIntOrNull(),
        season = if (mediaType == SubmissionMediaType.TV) season.toIntOrNull() else null,
        format = format?.raw,
        alsoIncludes = format?.let { main -> case.alsoIncludes(main).map { it.raw } },
        editionName = editionName.collapsedSpaces().ifEmpty { null },
        editionTags = editionTags.toList().ifEmpty { null },
        studioLabel = studioLabel.collapsedSpaces().ifEmpty { null },
        discCount = discCount.toIntOrNull(),
    )

    /** [name] typed, and the tags it suggests (from [tags]) picked or cleared, except touched ones. */
    fun withEditionName(name: String, tags: List<EditionTagDTO>): UnknownTitleForm {
        val suggested = suggestedEditionTags(name, tags)
        val untouched = tags.map { it.tag }.filterNot { it in touchedTags }
        val kept = editionTags.filterTo(LinkedHashSet()) { it in touchedTags || it !in untouched }
        val picked = kept + untouched.filter { it in suggested }
        return copy(editionName = name, editionTags = picked)
    }

    fun withTagToggled(tag: String): UnknownTitleForm =
        copy(
            editionTags = if (tag in editionTags) editionTags - tag else editionTags + tag,
            touchedTags = touchedTags + tag,
        )

    companion object {
        const val MAX_DISC_COUNT = 999
        const val MAX_EDITION_NAME = 120
        const val MAX_STUDIO_LABEL = 100
    }
}

private fun String.collapsedSpaces() = trim().replace(Regex("\\s+"), " ")

/**
 * The barcode sheet over Discover (blueprint §14, iOS `BarcodeScanStore` and the form state
 * `BarcodeFlowView` keeps): scan, look the barcode up, and either show the title or take a
 * description of the disc, with photos of its case (DEC-45), for the server to match.
 *
 * Scoped to the Discover screen; [open] and [close] start each scan afresh, as iOS makes a new
 * store each time it presents the sheet. A request still in flight when the user scans again or
 * closes the sheet is cancelled, so its answer can't land on the next scan.
 *
 * Actions return their [Job] so tests can wait for them; the UI ignores it.
 */
@HiltViewModel
class BarcodeScanViewModel @Inject constructor(
    private val service: BarcodeService,
    private val editions: EditionService,
    private val tagStore: EditionTagStore,
    private val photoEncoder: DiscPhotoEncoder,
    private val backPhotoReader: BackPhotoBarcodeReader,
    private val genreStore: GenreStore,
    private val searchStore: SearchStore,
    private val libraryStore: LibraryStore,
) : ViewModel() {

    /** The dispute form, while [phase] is [BarcodeScanPhase.Disputing]. */
    val dispute = BarcodeDisputeEditor(viewModelScope, service, editions, tagStore)

    /** The found step's dispute link is reading what the form needs (a series' seasons). */
    var preparingDispute by mutableStateOf(false)
        private set

    var isOpen by mutableStateOf(false)
        private set

    var phase by mutableStateOf<BarcodeScanPhase>(BarcodeScanPhase.Scanning)
        private set

    /** Kept while the user goes to the server's match and back, as iOS refills the form from the last submission. */
    var form by mutableStateOf(UnknownTitleForm())
        private set

    /** The form as last sent, for the scan the add after "That's It" carries. */
    private var lastSubmitted: UnknownTitleForm? = null

    /** Why the last submission failed, shown above the form. */
    var submissionError by mutableStateOf<String?>(null)
        private set

    /** The edition tags the form offers (EP-093); empty until loaded, or if they couldn't be. */
    var tags by mutableStateOf<List<EditionTagDTO>>(emptyList())
        private set

    /** Approved labels for what's typed in the label field (EP-092). */
    var labelSuggestions by mutableStateOf<List<String>>(emptyList())
        private set

    /**
     * Whether the form asks for photos. A barcode the lookup didn't find (404) needs them; one
     * whose lookup failed may be on file already, so the photos are asked for only once the
     * server says so (`photo_required`).
     */
    var photosRequired by mutableStateOf(false)
        private set

    private val casePhotos = CasePhotos(viewModelScope, photoEncoder, backPhotoReader) { upc }

    val photos: Map<DiscPhotoKind, DiscPhoto> get() = casePhotos.photos

    /** The photo being prepared, if any. */
    val preparingPhoto: DiscPhotoKind? get() = casePhotos.preparing

    /** Why the last photo couldn't be used. */
    val photoError: String? get() = casePhotos.error

    /** What the back photo showed; null until one is read, or if it couldn't be. */
    val backPhotoCheck: BackPhotoCheck? get() = casePhotos.backCheck

    /** The form can be sent: its fields are, and every photo it needs is there. */
    val canSubmit: Boolean
        get() = form.canSubmit && preparingPhoto == null &&
            (!photosRequired || form.requiredPhotos.all { it in photos })

    private var upc: String? = null

    /**
     * The title whose scan's add found the barcode gone (`barcode_not_on_file`) and opened the
     * form ([openForm]): a match of the same title goes back to its add.
     */
    var addingTo: String? = null
        private set

    private var job: Job? = null
    private var labelJob: Job? = null
    private var tagsJob: Job? = null

    /** Starts a scan afresh, and loads the edition tags if they aren't yet (the returned job). */
    fun open(): Job? {
        reset()
        isOpen = true
        return loadTags()
    }

    fun close() {
        reset()
        isOpen = false
    }

    /**
     * A scan's add of [titleId] answered `422 barcode_not_on_file` (CLI-62, as iOS CLI-33): the
     * form opens for [upc] as after a lookup's 404, photos required, under the app's banner.
     * "That's It" on the same title then goes back to that title's add ([accept]).
     */
    fun openForm(upc: String, titleId: String): Job? {
        val tags = open()
        this.upc = upc
        addingTo = titleId
        photosRequired = true
        submissionError = LibraryAddError.BarcodeNotOnFile.userMessage
        phase = BarcodeScanPhase.Unknown(upc)
        return tags
    }

    /** "Scan Again": back to the camera, forgetting this barcode and the form. */
    fun scanAgain() = reset()

    /**
     * The camera read [raw]. Looks it up; a title shows, and anything else (no title mapped, or
     * a failed lookup) goes to the form, as on iOS: submitting from it says what went wrong.
     */
    fun onBarcodeScanned(raw: String): Job? {
        if (!isOpen || phase != BarcodeScanPhase.Scanning) return null
        upc = raw
        phase = BarcodeScanPhase.Resolving(raw)
        return start {
            phase = try {
                // Titles get their genre names as they're mapped, so the table has to be there first.
                genreStore.loadIfNeeded()
                val release = service.lookupBarcode(raw)
                if (release == null) photosRequired = true
                release?.let { BarcodeScanPhase.Found(it.item, it.edition, it.format, it.alsoIncludes, it.yourDispute) }
                    ?: BarcodeScanPhase.Unknown(raw)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                BarcodeScanPhase.Unknown(raw)
            }
        }
    }

    fun editForm(change: (UnknownTitleForm) -> UnknownTitleForm) {
        if (phase is BarcodeScanPhase.Unknown) form = change(form)
    }

    /** The edition name, picking the tags it suggests (EP-093's keywords) for the user to confirm. */
    fun setEditionName(name: String) = editForm { it.withEditionName(name.take(UnknownTitleForm.MAX_EDITION_NAME), tags) }

    fun toggleTag(tag: String) = editForm { it.withTagToggled(tag) }

    /** The label field, and suggestions for it after a pause in typing. Any text is accepted. */
    fun setStudioLabel(text: String): Job? {
        if (phase !is BarcodeScanPhase.Unknown) return null
        form = form.copy(studioLabel = text.take(UnknownTitleForm.MAX_STUDIO_LABEL))
        labelJob?.cancel()
        val query = form.studioLabel.trim()
        if (query.length < LABEL_QUERY_MIN) {
            labelSuggestions = emptyList()
            return null
        }
        return viewModelScope.launch {
            delay(LABEL_DEBOUNCE_MILLIS)
            labelSuggestions = try {
                editions.labelSuggestions(query).filterNot { it.equals(query, ignoreCase = true) }.take(LABEL_SUGGESTIONS_SHOWN)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Suggestions are a convenience: the typed label is sent either way.
                emptyList()
            }
        }.also { labelJob = it }
    }

    /** A suggested label tapped: it replaces what was typed. */
    fun pickLabel(name: String) {
        if (phase !is BarcodeScanPhase.Unknown) return
        labelJob?.cancel()
        labelSuggestions = emptyList()
        form = form.copy(studioLabel = name)
    }

    /**
     * A photo the user took or picked, at the content URI [photoUri], for [kind]. It's prepared
     * for upload at once, so a photo that can't be read says so before the form is sent; the back
     * one is also read for the scanned barcode.
     */
    fun attachPhoto(kind: DiscPhotoKind, photoUri: String): Job? {
        if (phase !is BarcodeScanPhase.Unknown) return null
        return casePhotos.attach(kind, photoUri)
    }

    fun removePhoto(kind: DiscPhotoKind) {
        if (phase !is BarcodeScanPhase.Unknown) return
        casePhotos.remove(kind)
    }

    /** The camera or picker couldn't be opened (no permission, no camera app). */
    fun photoUnavailable(message: String) = casePhotos.unavailable(message)

    /** "Find Title": the server matches the form to a title for the user to confirm. */
    fun submit(): Job? {
        val upc = upc ?: return null
        if (phase !is BarcodeScanPhase.Unknown || !canSubmit) return null
        val submission = form.submission(upc)
        val sent = if (photosRequired) {
            SubmissionPhotos(
                front = photos[DiscPhotoKind.FRONT],
                back = photos[DiscPhotoKind.BACK],
                discs = photos[DiscPhotoKind.DISCS].takeIf { form.needsDiscsPhoto },
            )
        } else {
            SubmissionPhotos.NONE
        }
        submissionError = null
        casePhotos.clearError()
        lastSubmitted = form
        phase = BarcodeScanPhase.Submitting
        return start {
            phase = try {
                genreStore.loadIfNeeded()
                BarcodeScanPhase.Confirming(service.submitUnknownTitle(submission, sent))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                when (e) {
                    // The lookup had failed, and the barcode isn't on file: now the photos are needed.
                    BarcodeServiceError.PhotosRequired -> photosRequired = true
                    is BarcodeServiceError.InvalidEdition -> if (e.code == "invalid_edition_tag") reloadTags()
                    else -> Unit
                }
                submissionError = e.userFacingMessage
                BarcodeScanPhase.Unknown(upc)
            }
        }
    }

    /** "No, Try Again": back to the form as it was submitted. */
    fun backToForm() {
        val upc = upc ?: return
        if (phase !is BarcodeScanPhase.Confirming) return
        submissionError = null
        phase = BarcodeScanPhase.Unknown(upc)
    }

    /**
     * "View Details" / "That's It": closes the sheet and returns the title to open, with the scan
     * its add sends (CLI-62), which the detail screen will find in [SearchStore]. After the form,
     * the scan is the release the form left on file, so the add shows its case read-only. Null
     * unless a title is showing.
     */
    fun accept(): AcceptedScan? {
        val upc = upc ?: return null
        val accepted = when (val current = phase) {
            is BarcodeScanPhase.Found ->
                AcceptedScan(current.item, BarcodeScan(upc, current.format ?: MediaFormat.UNKNOWN, current.alsoIncludes))
            is BarcodeScanPhase.Confirming -> AcceptedScan(current.item, (lastSubmitted ?: form).scan(upc))
            else -> return null
        }
        searchStore.showScanned(accepted.item, accepted.scan)
        close()
        return accepted
    }

    /**
     * "Something wrong with these details?" or "Change Your Report": opens the dispute form on
     * the release, overlaid by the user's open report of it. A series first reads its release's
     * seasons (EP-030b), which the scan doesn't carry.
     */
    fun startDispute(): Job? {
        val found = phase as? BarcodeScanPhase.Found ?: return null
        val upc = upc ?: return null
        if (preparingDispute) return null
        preparingDispute = true
        return start {
            try {
                val release = service.disputedRelease(upc, found)
                dispute.open(release, found.yourDispute)
                phase = BarcodeScanPhase.Disputing(found)
            } finally {
                preparingDispute = false
            }
        }
    }

    /** "Cancel" on the form: back to the scan result as it was. */
    fun cancelDispute() {
        val disputing = phase as? BarcodeScanPhase.Disputing ?: return
        dispute.close()
        phase = disputing.found
    }

    /**
     * "Send Report". Once filed, the scan result shows the report as under review, which is the
     * confirmation (no toast: the sheet covers them, as on iOS). A disputed title moves the
     * user's scanned copies of the release under it, so the library is read again.
     */
    fun sendDispute(): Job? {
        val disputing = phase as? BarcodeScanPhase.Disputing ?: return null
        return dispute.send { filed ->
            if (phase == disputing) phase = disputing.found.copy(yourDispute = filed)
            if (BarcodeDisputeForm.FIELD_TITLE in filed.fields) viewModelScope.launch { libraryStore.load() }
        }
    }

    /** Tag name → label, for showing an edition. */
    val tagLabels: Map<String, String> get() = tags.associate { it.tag to it.label }

    private fun loadTags(): Job? {
        if (tags.isNotEmpty()) return null
        tagsJob?.cancel()
        return viewModelScope.launch { tags = tagStore.tags() }.also { tagsJob = it }
    }

    /** The server refused a tag from the list: load it again and drop the tags it no longer has. */
    private fun reloadTags() {
        tagStore.invalidate()
        tags = emptyList()
        tagsJob = viewModelScope.launch {
            val fresh = tagStore.tags()
            tags = fresh
            if (fresh.isNotEmpty()) {
                val known = fresh.mapTo(HashSet()) { it.tag }
                form = form.copy(editionTags = form.editionTags.filterTo(LinkedHashSet()) { it in known })
            }
        }
    }

    private fun start(block: suspend CoroutineScope.() -> Unit): Job = viewModelScope.launch(block = block).also { job = it }

    private fun reset() {
        job?.cancel()
        job = null
        labelJob?.cancel()
        labelJob = null
        upc = null
        addingTo = null
        lastSubmitted = null
        phase = BarcodeScanPhase.Scanning
        form = UnknownTitleForm()
        submissionError = null
        labelSuggestions = emptyList()
        photosRequired = false
        casePhotos.clear()
        dispute.close()
        preparingDispute = false
    }

    internal companion object {
        const val LABEL_DEBOUNCE_MILLIS = 250L
        const val LABEL_QUERY_MIN = 2
        const val LABEL_SUGGESTIONS_SHOWN = 5
    }
}
