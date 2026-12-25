package com.flykpicks.android.ui.screens.search

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.flykpicks.android.api.endpoints.EditionTagDTO
import com.flykpicks.android.api.endpoints.TitleReleaseDTO
import com.flykpicks.android.api.userFacingMessage
import com.flykpicks.android.model.BarcodeDisputeDTO
import com.flykpicks.android.model.LibraryItemImpl
import com.flykpicks.android.model.enums.MediaFormat
import com.flykpicks.android.model.enums.MediaType
import com.flykpicks.android.service.BarcodeDisputeError
import com.flykpicks.android.service.BarcodeService
import com.flykpicks.android.service.BarcodeServiceError
import com.flykpicks.android.service.EditionService
import com.flykpicks.android.store.EditionTagStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The dispute form's state (DEC-32, CLI-60), for the screen it opens from: the scan sheet, or a
 * library copy's edit sheet. Each owner gives it its own [scope] and decides what a filed report
 * does next; this only keeps the form, its suggestions and the request in flight.
 */
class BarcodeDisputeEditor(
    private val scope: CoroutineScope,
    private val service: BarcodeService,
    private val editions: EditionService,
    private val tagStore: EditionTagStore,
) {
    /** Null while the form isn't open. */
    var form by mutableStateOf<BarcodeDisputeForm?>(null)
        private set

    /** Why the last send failed, shown above the form. */
    var error by mutableStateOf<String?>(null)
        private set

    var isSending by mutableStateOf(false)
        private set

    /** The edition tags (EP-093); empty until loaded, or if they couldn't be. */
    var tags by mutableStateOf<List<EditionTagDTO>>(emptyList())
        private set

    /** Approved labels for what's typed in the label field (EP-092). */
    var labelSuggestions by mutableStateOf<List<String>>(emptyList())
        private set

    private var labelJob: Job? = null
    private var sendJob: Job? = null

    val canSend: Boolean get() = form?.canSend == true && !isSending

    /** Opens the form on [release], overlaid by [report] when the user is changing their report. */
    fun open(release: DisputedRelease, report: BarcodeDisputeDTO?): Job {
        close()
        form = BarcodeDisputeForm.open(release, report)
        return scope.launch { if (tags.isEmpty()) tags = tagStore.tags() }
    }

    fun close() {
        sendJob?.cancel()
        sendJob = null
        labelJob?.cancel()
        labelJob = null
        form = null
        error = null
        isSending = false
        labelSuggestions = emptyList()
    }

    fun edit(change: (DisputeFields) -> DisputeFields) {
        if (isSending) return
        form = form?.edit(change)
    }

    fun toggleTag(tag: String) = edit { it.copy(editionTags = if (tag in it.editionTags) it.editionTags - tag else it.editionTags + tag) }

    /** The label field, and suggestions for it after a pause in typing. Any text is accepted. */
    fun setStudioLabel(text: String): Job? {
        if (form == null || isSending) return null
        edit { it.copy(studioLabel = text.take(UnknownTitleForm.MAX_STUDIO_LABEL)) }
        labelJob?.cancel()
        val query = form?.fields?.studioLabel?.trim().orEmpty()
        if (query.length < BarcodeScanViewModel.LABEL_QUERY_MIN) {
            labelSuggestions = emptyList()
            return null
        }
        return scope.launch {
            delay(BarcodeScanViewModel.LABEL_DEBOUNCE_MILLIS)
            labelSuggestions = try {
                editions.labelSuggestions(query).filterNot { it.equals(query, ignoreCase = true) }
                    .take(BarcodeScanViewModel.LABEL_SUGGESTIONS_SHOWN)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
        }.also { labelJob = it }
    }

    fun pickLabel(name: String) {
        labelJob?.cancel()
        labelSuggestions = emptyList()
        edit { it.copy(studioLabel = name) }
    }

    /**
     * "Send Report". [onFiled] gets the report the server stored, and the form closes. A form
     * that differs from the release in nothing sends nothing and says so, as the server would.
     */
    fun send(onFiled: (BarcodeDisputeDTO) -> Unit): Job? {
        val current = form ?: return null
        if (!canSend) return null
        val request = current.request()
        if (request == null) {
            error = BarcodeDisputeError.NoChange.userMessage
            return null
        }
        error = null
        isSending = true
        return scope.launch {
            try {
                val filed = service.fileDispute(request)
                close()
                onFiled(filed)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is BarcodeServiceError.InvalidEdition && e.code == "invalid_edition_tag") reloadTags()
                error = e.userFacingMessage
                isSending = false
            }
        }.also { sendJob = it }
    }

    /** The server refused a tag from the list: load it again and drop the tags it no longer has. */
    private fun reloadTags() {
        tagStore.invalidate()
        tags = emptyList()
        scope.launch {
            val fresh = tagStore.tags()
            tags = fresh
            if (fresh.isNotEmpty()) {
                val known = fresh.mapTo(HashSet()) { it.tag }
                edit { it.copy(editionTags = it.editionTags.filterTo(LinkedHashSet()) { tag -> tag in known }) }
            }
        }
    }
}

/**
 * The release a scan found, for its dispute form. A series' seasons aren't in the scan's answer,
 * so they're read from the title's releases (EP-030b), matched by barcode; when that fails the
 * seasons start blank.
 */
suspend fun BarcodeService.disputedRelease(upc: String, found: BarcodeScanPhase.Found): DisputedRelease {
    val isSeries = found.item.mediaType == MediaType.TV
    val seasons = if (isSeries) {
        try {
            releases(found.item.flyksId).firstOrNull { sameBarcode(it.upc, upc) }?.knownSeasons
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    } else {
        null
    }
    return DisputedRelease(
        upc = upc,
        title = found.item.title,
        mediaType = if (isSeries) SubmissionMediaType.TV else SubmissionMediaType.MOVIE,
        year = found.item.releaseDate.take(4).takeIf { it.length == 4 },
        format = found.format,
        alsoIncludes = found.alsoIncludes.toSet(),
        edition = found.edition,
        seasons = seasons,
    )
}

/**
 * The release of a library [copy], for its dispute form. Its barcode is its open report's, or
 * its release's on EP-030b. The release's own values come from EP-030b too; when the user's
 * title dispute has moved the copy under another title the release isn't listed there, so the
 * copy's own values stand in (a scanned copy keeps its release's, all but the title), and the
 * release's title and seasons start unknown.
 *
 * Never reads the scan (EP-029a), which the server counts as a scan. Throws
 * [BarcodeDisputeError.BarcodeUnknown] when neither source has a barcode.
 */
suspend fun BarcodeService.disputedRelease(copy: LibraryItemImpl): DisputedRelease {
    val release: TitleReleaseDTO? = copy.mediaReleaseId?.let { id ->
        try {
            releases(copy.titleId).firstOrNull { it.mediaReleaseId == id }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // With an open report its barcode is enough; without one there is nothing to send.
            if (copy.openDispute == null) throw e
            null
        }
    }
    val upc = copy.openDispute?.upc ?: release?.upc ?: throw BarcodeDisputeError.BarcodeUnknown
    val isSeries = copy.mediaType == MediaType.TV
    return DisputedRelease(
        upc = upc,
        title = copy.title.takeIf { release != null },
        mediaType = if (isSeries) SubmissionMediaType.TV else SubmissionMediaType.MOVIE,
        year = copy.year.takeIf { release != null && it > 0 }?.toString(),
        format = if (release != null) MediaFormat.fromRaw(release.format) else MediaFormat.fromRaw(copy.formatRaw),
        alsoIncludes = (release?.alsoIncludes?.mapNotNull(MediaFormat::fromRaw) ?: copy.alsoIncludes).toSet(),
        edition = if (release != null) release.edition else copy.releaseEdition,
        seasons = release?.knownSeasons?.takeIf { isSeries },
    )
}

/** EP-030b's seasons, or null for an empty list, which says the coverage isn't known. */
private val TitleReleaseDTO.knownSeasons: List<Int>? get() = seasons.takeIf { it.isNotEmpty() }

/**
 * Whether two barcodes are the same, as the server matches them: digits only, padded to the
 * 14 digits of a GTIN-14. A UPC-E isn't expanded, so it matches only itself.
 */
internal fun sameBarcode(a: String, b: String): Boolean {
    fun gtin(code: String) = code.filter(Char::isDigit).padStart(14, '0')
    return a.any(Char::isDigit) && gtin(a) == gtin(b)
}
