package com.flykpicks.android.ui.screens.library

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.flykpicks.android.api.ApiError
import com.flykpicks.android.api.endpoints.FlykSource
import com.flykpicks.android.api.userFacingMessage
import com.flykpicks.android.model.LibraryItemImpl
import com.flykpicks.android.model.SeasonSummaryDTO
import com.flykpicks.android.model.enums.ItemCondition
import com.flykpicks.android.model.enums.MediaFormat
import com.flykpicks.android.model.enums.MediaType
import com.flykpicks.android.model.enums.NoLongerOwnedReason
import com.flykpicks.android.model.summary
import com.flykpicks.android.service.AssetService
import com.flykpicks.android.service.BarcodeService
import com.flykpicks.android.service.EditionService
import com.flykpicks.android.service.LibraryUpdateError
import com.flykpicks.android.store.EditionTagStore
import com.flykpicks.android.store.LibraryState
import com.flykpicks.android.store.LibraryStore
import com.flykpicks.android.store.RemoveOutcome
import com.flykpicks.android.ui.components.EditLibraryItemState
import com.flykpicks.android.ui.components.RemoveCopyText
import com.flykpicks.android.ui.components.ScannedCopyDetails
import com.flykpicks.android.ui.components.ToastStore
import com.flykpicks.android.ui.navigation.NavRoutes
import com.flykpicks.android.ui.screens.search.BarcodeDisputeEditor
import com.flykpicks.android.ui.screens.search.CaseAnswer
import com.flykpicks.android.ui.screens.search.caseFormatsText
import com.flykpicks.android.ui.screens.search.disputedRelease
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.time.Instant
import javax.inject.Inject

/** The copy open in the edit sheet, and what the sheet shows. */
data class LibraryItemEdit(
    val itemId: String,
    val sheet: EditLibraryItemState,
    /** The copy as the sheet opened on it. */
    val copy: LibraryItemImpl? = null,
)

/**
 * One owned title: its copies, and for a series its seasons (iOS `LibraryItemDetailView` and
 * `TVSeasonDetailView`). The season screen works on what the title screen fetched, so the two
 * share this ViewModel, scoped to the title screen.
 *
 * Opening the screen reads the title's copies from the server (CLI-59), which the server counts
 * as the title's view from the library. The copies the app already holds show until it answers.
 *
 * Actions return their [Job] so tests can wait for them; the UI ignores it.
 */
@HiltViewModel
class LibraryItemDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val store: LibraryStore,
    private val assetService: AssetService,
    private val toastStore: ToastStore,
    private val barcodeService: BarcodeService,
    editions: EditionService,
    private val tagStore: EditionTagStore,
) : ViewModel() {

    /**
     * The dispute form for a scanned copy's release (DEC-32, CLI-60), opened from its edit sheet,
     * which it replaces. Open while its form isn't null.
     */
    val dispute = BarcodeDisputeEditor(viewModelScope, barcodeService, editions, tagStore)

    /** The catalog title id. Every copy of the title shares it. */
    val titleId: String = checkNotNull(savedStateHandle[NavRoutes.ARG_TITLE_ID]) { "Missing title id" }

    /**
     * Where the screen was opened from, sent with its read: the library, or a most-valuable copy
     * on Collection Insights. An owned title opens this screen wherever it is tapped, so the open
     * counts as a library view (user, 2026-12-24).
     */
    private val source: String = savedStateHandle[NavRoutes.ARG_SOURCE] ?: FlykSource.LIBRARY_DETAIL

    val library: StateFlow<LibraryState> = store.state

    /** Every season of the series, owned or not. Empty for films, and when the fetch failed. */
    var seasons by mutableStateOf<List<SeasonSummaryDTO>>(emptyList())
        private set

    var seasonsLoading by mutableStateOf(false)
        private set

    /** The seasons are asked for once per screen, as soon as the title is known to be a series. */
    private var seasonsRequested = false

    var edit by mutableStateOf<LibraryItemEdit?>(null)
        private set

    /** A season change or a copy's removal is in flight; the buttons that start one are disabled. */
    var isUpdating by mutableStateOf(false)
        private set

    var updateError by mutableStateOf<String?>(null)
        private set

    /** Why the title couldn't be read, when the app holds none of its copies to show instead. */
    var loadError by mutableStateOf<String?>(null)
        private set

    /**
     * True once the server has said which copies of the title are owned since the screen opened:
     * its read answered, or a change to the title was accepted. Until then, holding no copies
     * means "not read yet", not "gone".
     */
    var titleKnown by mutableStateOf(false)
        private set

    /**
     * When "Add All Seasons" can be tried again after a 429 (DEC-41: it spends the `media` budget,
     * as a title's detail does). Null when nothing is waiting.
     */
    var allSeasonsRetryAt by mutableStateOf<Instant?>(null)
        private set

    /** The copy that would lose its last season, awaiting "Remove this copy?". */
    var pendingCopyRemoval by mutableStateOf<String?>(null)
        private set

    /** Set once a copy is removed from the season screen, which then closes, as on iOS. */
    var seasonScreenShouldClose by mutableStateOf(false)
        private set

    /**
     * While true, an empty title isn't final: a removal shown ahead of the server's answer may
     * yet be undone. The screens wait for it before closing themselves.
     */
    val isBusy: Boolean get() = isUpdating || edit?.sheet?.isBusy == true

    /** The title has left the library, so the title and season screens close themselves. */
    fun isGone(library: LibraryState): Boolean = titleKnown && library.items(titleId).isEmpty() && !isBusy

    init {
        viewModelScope.launch {
            store.titleUpdates.collect { if (it.titleId == titleId) titleKnown = true }
        }
        load()
    }

    /**
     * Reads the title's copies (CLI-59). Also the retry when the title couldn't be shown, which
     * the server counts as another view, as reopening the screen would be.
     */
    fun load(): Job = viewModelScope.launch {
        loadError = null
        // With copies already held, the seasons needn't wait for the read.
        loadSeasons()
        try {
            val read = store.refreshTitle(titleId, source)
            titleKnown = true
            if (read != null && read.items.isEmpty() && !isBusy) toastStore.show(NO_LONGER_OWNED)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Copies already held stay on screen as they were.
            if (store.state.value.items(titleId).isEmpty()) loadError = e.userFacingMessage
        }
        loadSeasons()
    }

    private fun loadSeasons() {
        val title = store.state.value.items(titleId).firstOrNull() ?: return
        if (title.mediaType != MediaType.TV || seasonsRequested) return
        seasonsRequested = true
        seasonsLoading = true
        viewModelScope.launch {
            try {
                seasons = assetService.fetchSeasons(titleId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The screen says "Season information unavailable."
                seasons = emptyList()
            } finally {
                seasonsLoading = false
            }
        }
    }

    // MARK: Edit sheet

    /** [title] and [posterUrl] are what the sheet's header shows; the season screen passes its own. */
    fun startEditing(
        copy: LibraryItemImpl,
        title: String = copy.title,
        posterUrl: String? = copy.posterUrl,
        canRemove: Boolean = true,
    ) {
        edit = LibraryItemEdit(
            itemId = copy.id,
            sheet = EditLibraryItemState(
                title, posterUrl, copy.format, copy.condition,
                currentAlsoIncludes = copy.alsoIncludes, canRemove = canRemove, scanned = scannedDetails(copy),
                currentMissing = copy.missingFormats,
                otherCopies = store.state.value.items(titleId).count { it.id != copy.id },
            ),
            copy = copy,
        )
        // The edition's tags are named from EP-093's list, loaded once per run.
        if (copy.isScanned && copy.releaseEdition?.editionTags.orEmpty().isNotEmpty() && tagStore.labels.isEmpty()) {
            viewModelScope.launch {
                tagStore.tags()
                updateSheet(copy.id) { sheet -> sheet.copy(scanned = sheet.scanned?.copy(edition = copy.releaseEdition?.summary(tagStore.labels))) }
            }
        }
    }

    /** A scanned copy's read-only format and edition (DEC-33), or null for a copy added by hand. */
    private fun scannedDetails(copy: LibraryItemImpl): ScannedCopyDetails? {
        if (!copy.isScanned) return null
        // Named from the server's token, so one this build doesn't know reads "Not sure" too.
        val main = MediaFormat.fromRaw(copy.formatRaw)?.displayName ?: NOT_SURE
        return ScannedCopyDetails(
            formats = caseFormatsText(main, copy.alsoIncludes),
            edition = copy.releaseEdition?.summary(tagStore.labels),
            openDispute = copy.openDispute,
        )
    }

    fun selectFormat(format: MediaFormat) = updateSheet { it.withFormat(format) }

    /** "Anything else in the case?" on a copy added by hand (LIB-11, CLI-61). */
    fun answerCase(answer: CaseAnswer) = updateSheet { it.copy(case = answer) }

    fun selectCondition(condition: ItemCondition) = updateSheet { it.copy(condition = condition) }

    /** A switch under "Missing from the case" (LIB-14, DEC-34): sent with Save. */
    fun toggleMissing(format: MediaFormat) = updateSheet { it.togglingMissing(format) }

    fun cancelEdit() {
        edit = null
    }

    /**
     * EP-041 when the format, case or condition changed, then EP-041b when the missing discs did
     * (CLI-34 (3)), each answer put in place as it arrives. After the first is in, the sheet takes
     * it as saved, so a retry of a failed second sends only the second. A copy another device
     * removed closes the sheet and says so.
     */
    fun saveEdit(): Job = viewModelScope.launch {
        val editing = edit ?: return@launch
        val sheet = editing.sheet
        if (!sheet.canSave) return@launch
        updateSheet(editing.itemId) { it.copy(isSaving = true, errorMessage = null) }
        // A scanned copy's format can't change, so it goes back as the server gave it.
        val formatRaw = editing.copy?.takeIf { sheet.scanned != null }?.formatRaw ?: sheet.format.raw
        try {
            if (sheet.copyChanged) {
                store.updateItem(editing.itemId, sheet.format, sheet.condition, formatRaw, sheet.alsoIncludes)
                updateSheet(editing.itemId) {
                    it.copy(
                        currentFormat = sheet.format,
                        currentCondition = sheet.condition,
                        currentAlsoIncludes = sheet.alsoIncludes ?: it.currentAlsoIncludes,
                        currentMissing = it.caseFormats.filter { format -> format in it.currentMissing },
                    )
                }
            }
            if (sheet.missingChanged) store.updateMissingFormats(editing.itemId, sheet.missingToSend)
            closeSheet(editing.itemId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: LibraryUpdateError.CopyNoLongerOwned) {
            closeSheet(editing.itemId)
            toastStore.show(e.userMessage)
        } catch (e: Exception) {
            updateSheet(editing.itemId) { it.copy(isSaving = false, errorMessage = e.userFacingMessage) }
        }
    }

    /**
     * Removes the copy being edited, with the owner's [reason] (null when skipped). When it was
     * the title's last, the screen closes itself.
     */
    fun removeEdited(reason: NoLongerOwnedReason? = null): Job = viewModelScope.launch {
        val editing = edit ?: return@launch
        if (editing.sheet.isBusy) return@launch
        updateSheet(editing.itemId) { it.copy(isRemoving = true, errorMessage = null) }
        try {
            toastStore.show(removalToast(store.removeItem(editing.itemId, reason), reason))
            closeSheet(editing.itemId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            updateSheet(editing.itemId) { it.copy(isRemoving = false, errorMessage = e.userFacingMessage) }
        }
    }

    // MARK: Dispute

    /** The edit sheet the open dispute form came from; Back returns to it as it was (iOS pushes the form on it). */
    private var disputedFrom: LibraryItemEdit? = null

    /**
     * "Something wrong with these details?" or "Change Your Report" on a scanned copy's sheet:
     * finds the copy's release and opens the dispute form on it in place of the sheet. A copy
     * whose barcode can't be found says so on the sheet.
     */
    fun startDispute(): Job? {
        val editing = edit ?: return null
        val scanned = editing.sheet.scanned ?: return null
        if (editing.sheet.isBusy) return null
        // The library may have been read again since the sheet opened (a report filed since).
        val copy = store.state.value.item(editing.itemId) ?: editing.copy ?: return null
        updateSheet(editing.itemId) { it.copy(errorMessage = null, scanned = scanned.copy(isPreparingDispute = true)) }
        return viewModelScope.launch {
            try {
                val release = barcodeService.disputedRelease(copy)
                val sheet = edit?.takeIf { it.itemId == editing.itemId } ?: return@launch
                dispute.open(release, copy.openDispute)
                disputedFrom = sheet.copy(sheet = sheet.sheet.copy(scanned = sheet.sheet.scanned?.copy(isPreparingDispute = false)))
                closeSheet(editing.itemId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                updateSheet(editing.itemId) { it.copy(errorMessage = e.userFacingMessage) }
            } finally {
                updateSheet(editing.itemId) { it.copy(scanned = it.scanned?.copy(isPreparingDispute = false)) }
            }
        }
    }

    /** Back (or Cancel) on the form: the edit sheet again, with what was changed on it, while its copy is still held. */
    fun cancelDispute() {
        dispute.close()
        val from = disputedFrom ?: return
        disputedFrom = null
        if (edit == null && store.state.value.item(from.itemId) != null) edit = from
    }

    /**
     * "Send Report". Once filed, the form and its edit sheet both close (as on iOS); a thank-you
     * toast on the title screen, and the library read again in full, for the copy's `openDispute`
     * and, after a title dispute, the copies the server moved. The full read, not this title's:
     * that one counts as a view of the title (DEC-19). A title left with no copy closes its screens.
     */
    fun sendDispute(): Job? = dispute.send {
        disputedFrom = null
        toastStore.show(REPORT_FILED)
        viewModelScope.launch { store.load() }
    }

    // A request can outlive the sheet it started from, so its result only touches that sheet.
    private fun updateSheet(itemId: String? = null, change: (EditLibraryItemState) -> EditLibraryItemState) {
        val current = edit ?: return
        if (itemId == null || current.itemId == itemId) edit = current.copy(sheet = change(current.sheet))
    }

    private fun closeSheet(itemId: String) {
        if (edit?.itemId == itemId) edit = null
    }

    // MARK: Seasons

    /** Gives [copy] every season the catalog lists. */
    fun addAllSeasons(copy: LibraryItemImpl): Job = updateSeasons {
        try {
            store.updateOwnedSeasons(copy.id, ownedSeasons = null, selectAllSeasons = true)
            allSeasonsRetryAt = null
        } catch (e: ApiError.RateLimited) {
            allSeasonsRetryAt = e.nextAllowedAt
            throw e
        }
    }

    fun addSeason(copy: LibraryItemImpl, seasonNumber: Int): Job = updateSeasons {
        val seasons = (copy.ownedSeasons.orEmpty() + seasonNumber).distinct().sorted()
        store.updateOwnedSeasons(copy.id, seasons, selectAllSeasons = false)
    }

    /**
     * Takes one season off a copy that lists its seasons. The server won't store an empty list,
     * so when it is the copy's last season this asks whether to remove the copy instead (and
     * returns null: nothing was sent).
     */
    fun removeSeason(copy: LibraryItemImpl, seasonNumber: Int): Job? {
        val remaining = copy.ownedSeasons?.filter { it != seasonNumber } ?: return null
        if (remaining.isEmpty()) {
            pendingCopyRemoval = copy.id
            return null
        }
        return updateSeasons { store.updateOwnedSeasons(copy.id, remaining.sorted(), selectAllSeasons = false) }
    }

    fun cancelCopyRemoval() {
        pendingCopyRemoval = null
    }

    /** The answer to "Why is it leaving?" for the copy losing its last season; null skips the reason. */
    fun confirmCopyRemoval(reason: NoLongerOwnedReason? = null): Job {
        val itemId = pendingCopyRemoval
        pendingCopyRemoval = null
        return updateSeasons {
            if (itemId == null) return@updateSeasons
            toastStore.show(removalToast(store.removeItem(itemId, reason), reason))
            seasonScreenShouldClose = true
        }
    }

    fun onSeasonScreenClosed() {
        seasonScreenShouldClose = false
    }

    fun dismissUpdateError() {
        updateError = null
    }

    private fun updateSeasons(change: suspend () -> Unit): Job = viewModelScope.launch {
        if (isUpdating) return@launch
        isUpdating = true
        try {
            change()
        } catch (e: CancellationException) {
            throw e
        } catch (e: LibraryUpdateError.CopyNoLongerOwned) {
            // The store has dropped the copy; there is nothing to retry.
            toastStore.show(e.userMessage)
        } catch (e: Exception) {
            updateError = e.userFacingMessage
        } finally {
            isUpdating = false
        }
    }

    /** What a removal says once the server has it (CLI-34). */
    private fun removalToast(outcome: RemoveOutcome, reason: NoLongerOwnedReason?): String =
        if (outcome == RemoveOutcome.ALREADY_GONE) RemoveCopyText.GONE_ELSEWHERE else RemoveCopyText.toast(reason)

    private companion object {
        /** When the read finds no copy left, as after a removal on another device. */
        const val NO_LONGER_OWNED = "No longer in your library"

        /** A dispute filed from the library (agreed with iOS, CLI-31). */
        const val REPORT_FILED = "Thanks. We’ll review your report."

        /** A scanned copy's `UNKNOWN` format. */
        const val NOT_SURE = "Not sure"
    }
}
