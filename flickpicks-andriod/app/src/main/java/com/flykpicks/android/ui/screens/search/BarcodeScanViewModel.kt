package com.flykpicks.android.ui.screens.search

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.flykpicks.android.api.endpoints.BarcodeSubmission
import com.flykpicks.android.api.userFacingMessage
import com.flykpicks.android.model.MediaItemImpl
import com.flykpicks.android.model.enums.MediaFormat
import com.flykpicks.android.service.BarcodeService
import com.flykpicks.android.store.GenreStore
import com.flykpicks.android.store.SearchStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Where a scan has got to (iOS `BarcodeScanStore.Phase`). */
sealed interface BarcodeScanPhase {
    /** The camera is looking for a barcode. */
    data object Scanning : BarcodeScanPhase

    /** A barcode was read and is being looked up. The camera stays up behind a spinner. */
    data class Resolving(val upc: String) : BarcodeScanPhase

    /** The barcode is a catalog title. */
    data class Found(val item: MediaItemImpl) : BarcodeScanPhase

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

/** What the user has typed about a disc nobody has mapped yet (iOS `UnknownTitleFormView`'s fields). */
data class UnknownTitleForm(
    val title: String = "",
    val mediaType: SubmissionMediaType = SubmissionMediaType.MOVIE,
    /** Digits only. */
    val year: String = "",
    /** Digits only; sent for a series alone. */
    val season: String = "",
    val format: MediaFormat = MediaFormat.BLURAY,
    val edition: String = "",
    val distributor: String = "",
) {
    val canSubmit: Boolean get() = title.isNotBlank()

    fun submission(upc: String) = BarcodeSubmission(
        upc = upc,
        title = title.trim(),
        mediaType = mediaType.raw,
        year = year.toIntOrNull(),
        season = if (mediaType == SubmissionMediaType.TV) season.toIntOrNull() else null,
        format = format.raw,
        edition = edition.trim().ifEmpty { null },
        distributor = distributor.trim().ifEmpty { null },
    )
}

/**
 * The barcode sheet over Discover (blueprint §14, iOS `BarcodeScanStore` and the form state
 * `BarcodeFlowView` keeps): scan, look the barcode up, and either show the title or take a
 * description of the disc for the server to match.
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
    private val genreStore: GenreStore,
    private val searchStore: SearchStore,
) : ViewModel() {

    var isOpen by mutableStateOf(false)
        private set

    var phase by mutableStateOf<BarcodeScanPhase>(BarcodeScanPhase.Scanning)
        private set

    /** Kept while the user goes to the server's match and back, as iOS refills the form from the last submission. */
    var form by mutableStateOf(UnknownTitleForm())
        private set

    /** Why the last submission failed, shown above the form. */
    var submissionError by mutableStateOf<String?>(null)
        private set

    private var upc: String? = null
    private var job: Job? = null

    fun open() {
        reset()
        isOpen = true
    }

    fun close() {
        reset()
        isOpen = false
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
                service.lookupBarcode(raw)?.let(BarcodeScanPhase::Found) ?: BarcodeScanPhase.Unknown(raw)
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

    /** "Find Title": the server matches the form to a title for the user to confirm. */
    fun submit(): Job? {
        val upc = upc ?: return null
        if (phase !is BarcodeScanPhase.Unknown || !form.canSubmit) return null
        val submission = form.submission(upc)
        submissionError = null
        phase = BarcodeScanPhase.Submitting
        return start {
            phase = try {
                genreStore.loadIfNeeded()
                BarcodeScanPhase.Confirming(service.submitUnknownTitle(submission))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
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
     * "View Details" / "That's It": closes the sheet and returns the title to open, which the
     * detail screen will find in [SearchStore]. Null unless a title is showing.
     */
    fun accept(): MediaItemImpl? {
        val item = when (val current = phase) {
            is BarcodeScanPhase.Found -> current.item
            is BarcodeScanPhase.Confirming -> current.item
            else -> return null
        }
        searchStore.showScanned(item)
        close()
        return item
    }

    private fun start(block: suspend CoroutineScope.() -> Unit): Job = viewModelScope.launch(block = block).also { job = it }

    private fun reset() {
        job?.cancel()
        job = null
        upc = null
        phase = BarcodeScanPhase.Scanning
        form = UnknownTitleForm()
        submissionError = null
    }
}
