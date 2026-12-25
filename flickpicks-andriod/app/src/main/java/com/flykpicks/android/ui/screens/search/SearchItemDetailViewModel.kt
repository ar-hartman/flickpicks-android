package com.flykpicks.android.ui.screens.search

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.flykpicks.android.api.ApiError
import com.flykpicks.android.api.endpoints.FlykSource
import com.flykpicks.android.api.userFacingMessage
import com.flykpicks.android.di.ApplicationScope
import com.flykpicks.android.image.BackPhotoBarcodeReader
import com.flykpicks.android.image.DiscPhotoEncoder
import com.flykpicks.android.model.BarcodeScan
import com.flykpicks.android.model.MediaItemImpl
import com.flykpicks.android.model.SeasonSummaryDTO
import com.flykpicks.android.model.enums.MediaType
import com.flykpicks.android.service.AssetService
import com.flykpicks.android.service.BarcodeService
import com.flykpicks.android.service.LibraryAddError
import com.flykpicks.android.store.EditionTagStore
import com.flykpicks.android.store.LibraryState
import com.flykpicks.android.store.LibraryStore
import com.flykpicks.android.store.RecommendationsStore
import com.flykpicks.android.store.SearchStore
import com.flykpicks.android.ui.components.AddToLibraryState
import com.flykpicks.android.ui.components.ReleaseList
import com.flykpicks.android.ui.navigation.NavRoutes
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * A title opened from Discover (blueprint §10.6, iOS `SearchItemDetailView`) and its "Add to
 * Inventory" sheet.
 *
 * The route carries the title's id and the `X-Flyk-Source` of the row it was opened from. The
 * title itself is the one that row shows, found in [SearchStore] or [RecommendationsStore]; after
 * process death those are empty, and it comes from the server instead.
 *
 * A title opened from a scan carries the scan ([scan]), and its add sends the barcode (DEC-26,
 * CLI-62). Any other add first lists the title's releases (EP-030b) for the user to match their
 * case to, as iOS CLI-33 does.
 *
 * Actions return their [Job] so tests can wait for them; the UI ignores it.
 */
@HiltViewModel
class SearchItemDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val searchStore: SearchStore,
    recommendationsStore: RecommendationsStore,
    private val libraryStore: LibraryStore,
    private val assetService: AssetService,
    private val barcodeService: BarcodeService,
    private val tagStore: EditionTagStore,
    photoEncoder: DiscPhotoEncoder,
    backPhotoReader: BackPhotoBarcodeReader,
    @ApplicationScope appScope: CoroutineScope,
) : ViewModel() {

    val flyksId: String = checkNotNull(savedStateHandle[NavRoutes.ARG_FLYKS_ID]) { "Missing flyksId" }

    /** Where the title was opened from; sent with every request this screen makes. */
    val source: String = checkNotNull(savedStateHandle[NavRoutes.ARG_SOURCE]) { "Missing source" }

    /** Null only while a title restored after process death is being fetched, or if that failed. */
    var item by mutableStateOf(searchStore.item(flyksId) ?: recommendationsStore.state.value.item(flyksId))
        private set

    /** Why the title couldn't be fetched, when there was nothing else to show. */
    var loadError by mutableStateOf<String?>(null)
        private set

    /** Every season of a series, for the add sheet. Empty for films, and when the fetch failed. */
    var seasons by mutableStateOf<List<SeasonSummaryDTO>>(emptyList())
        private set

    var seasonsLoading by mutableStateOf(false)
        private set

    var addSheet by mutableStateOf<AddToLibraryState?>(null)
        private set

    /**
     * The barcode the title was scanned from, which its add sends (CLI-62). Null for any other
     * open, and after process death (the add then lists the title's releases).
     */
    var scan by mutableStateOf(if (source == FlykSource.SEARCH_BARCODE) searchStore.scan(flyksId) else null)
        private set

    /** The case's front and back, for a scan's add that names its release's format (DEC-45 (7)). */
    val photos = CasePhotos(viewModelScope, photoEncoder, backPhotoReader) { addSheet?.scan?.upc }

    /** Edition tag names → labels, for the releases' edition lines (EP-093). */
    var tagLabels by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    /**
     * A scan's add found its barcode gone (`422 barcode_not_on_file`): the screen opens the disc
     * form for it, over this title, then calls [discFormOpened].
     */
    var discFormFor by mutableStateOf<String?>(null)
        private set

    private var releasesJob: Job? = null

    /** For "In Your Library" while [ownedCopies] isn't known. */
    val library: StateFlow<LibraryState> = libraryStore.state

    /**
     * How many copies of the title the user owns, as the server last said (CLI-59): this open's
     * fetch answers it as `ownedCopies`, and each change to the title after that (an add from
     * this screen, a removal from the Library tab) replaces it. Null while not known: before the
     * answer, or when the server couldn't count.
     */
    var ownedCopies by mutableStateOf<Int?>(null)
        private set

    /** A change to the title has reached [ownedCopies]; the fetch's count may have been read before it. */
    private var changedSinceOpen = false

    /**
     * The backend counts this request as the view of the title, attributed to [source]. It runs
     * in the application scope so that backing out at once still lets it through, as iOS's
     * unstructured task does. The screen waits for it only when it has nothing else to show;
     * otherwise its answer only updates the backdrop.
     */
    private val attribution: Deferred<Result<MediaItemImpl>> = appScope.async { fetchItem() }

    init {
        viewModelScope.launch {
            libraryStore.titleUpdates.collect { change ->
                if (change.titleId != flyksId) return@collect
                changedSinceOpen = true
                ownedCopies = change.items.size
            }
        }
        if (item != null) {
            loadSeasons()
            viewModelScope.launch {
                attribution.await().onSuccess {
                    adoptOwnership(it)
                    adoptBackdrop(it)
                }
            }
        } else {
            viewModelScope.launch { show(attribution.await()) }
        }
    }

    /**
     * "In Your Library": from the server's count when there is one, so an owned title shows as
     * owned whether or not the library has loaded. Until then, a guess from the copies the app
     * holds. This screen never reads the library's own route for it, which would count a second
     * view of the title (DEC-19).
     */
    fun isInLibrary(library: LibraryState): Boolean =
        ownedCopies?.let { it > 0 } ?: library.items(flyksId).isNotEmpty()

    /** After a failed fetch of a restored title. */
    fun retry(): Job = viewModelScope.launch {
        loadError = null
        show(fetchItem())
    }

    // MARK: Add sheet

    /**
     * "Add To Inventory". A scan's add opens on its release's details. A title add opens on the
     * title's releases, read now (not when the screen opened), and skips them when there are none.
     */
    fun openAddSheet(): Job? {
        val item = item ?: return null
        val isTV = item.mediaType == MediaType.TV
        val scan = scan
        photos.clear()
        loadTagLabels()
        return if (scan != null) {
            addSheet = AddToLibraryState(isTV, scan = scan)
            null
        } else {
            addSheet = AddToLibraryState(isTV, releases = ReleaseList.Loading)
            loadReleases()
        }
    }

    /** Not while saving: the sheet stays until the requests have answered. */
    fun cancelAddSheet() {
        if (addSheet?.isSaving == true) return
        closeAddSheet()
    }

    /** "Try Again" on the release list. */
    fun retryReleases(): Job? {
        val sheet = addSheet ?: return null
        if (sheet.releases != ReleaseList.Failed || sheet.isSaving) return null
        addSheet = sheet.copy(releases = ReleaseList.Loading)
        return loadReleases()
    }

    /**
     * The disc form opened over this title after a scan's add found its barcode gone. Once it
     * names this title, [addScanned] opens the add again; another title opens on its own screen.
     */
    fun discFormOpened() {
        discFormFor = null
    }

    /**
     * The scan sheet over this title settled on it again (the disc form's "That's It", or a new
     * scan of it): its add opens with [scan], the barcode as it's now on file.
     */
    fun addScanned(scan: BarcodeScan): Job? {
        this.scan = scan
        return openAddSheet()
    }

    fun attachPhoto(kind: DiscPhotoKind, photoUri: String): Job? {
        if (addSheet?.namesReleaseFormat != true) return null
        return photos.attach(kind, photoUri)
    }

    fun removePhoto(kind: DiscPhotoKind) = photos.remove(kind)

    fun photoUnavailable(message: String) = photos.unavailable(message)

    fun editAddSheet(change: (AddToLibraryState) -> AddToLibraryState) {
        val sheet = addSheet ?: return
        if (!sheet.isSaving) addSheet = change(sheet)
    }

    /**
     * Sends the sheet's requests one after another (several when seasons were picked in different
     * formats or conditions) and closes the sheet once all are in. If one fails, the seasons
     * already added drop out of the selection, so trying again doesn't add them twice (iOS does,
     * ios-gaps.md G34). A 429 (DEC-41) also keeps the selection, and Save waits for its deadline.
     */
    fun saveToLibrary(): Job = viewModelScope.launch {
        val item = item ?: return@launch
        val sheet = addSheet ?: return@launch
        val requests = sheet.requests() ?: return@launch
        val fillIn = if (sheet.namesReleaseFormat) photos.fillIn ?: return@launch else null
        if (sheet.isSaving) return@launch
        addSheet = sheet.copy(isSaving = true, errorMessage = null, retryAt = null)
        val added = mutableListOf<Int>()
        for (request in requests) {
            try {
                libraryStore.addFromSearchItem(
                    item,
                    request.format,
                    request.condition,
                    ownedSeasons = request.seasons,
                    // Only a whole series: "all seasons" of a movie is 400 invalid_seasons (CLI-74).
                    selectAllSeasons = request.selectAllSeasons,
                    // [] for No (iOS CLI-32); left out when the copy takes its release's formats.
                    alsoIncludes = request.alsoIncludes,
                    upc = request.upc,
                    mediaReleaseId = request.mediaReleaseId,
                    photos = fillIn,
                )
                request.seasons?.let(added::addAll)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed(sheet, e, added)
                return@launch
            }
        }
        closeAddSheet()
    }

    /** What an add's refusal does to the sheet. Seasons added before it drop out of the selection. */
    private fun failed(sheet: AddToLibraryState, e: Exception, added: List<Int>) {
        val current = addSheet ?: return
        when (e) {
            LibraryAddError.BarcodeNotOnFile -> {
                // The release is gone: the disc form opens for the barcode (agreed with iOS CLI-33).
                closeAddSheet()
                discFormFor = sheet.scan?.upc
                return
            }
            LibraryAddError.ReleaseNotForTitle -> {
                // The pick moved to another title: the list again, as it is now. A forced "Change".
                addSheet = current.changingRelease().copy(releases = ReleaseList.Loading, releaseNotice = e.userFacingMessage)
                loadReleases()
                return
            }
            else -> Unit
        }
        val message = if (added.isEmpty()) e.userFacingMessage else "Added ${seasonList(added)}. ${e.userFacingMessage}"
        var next = current.copy(
            isSaving = false,
            selectedSeasons = sheet.selectedSeasons - added.toSet(),
            errorMessage = message,
            retryAt = (e as? ApiError.RateLimited)?.nextAllowedAt,
        )
        val scan = sheet.scan
        if (e == LibraryAddError.FormatNeedsPhotos && scan != null && sheet.releaseFormat != null) {
            // The scanned release had no format after all: this add names it, with photos.
            next = next.copy(releaseFormatOpen = true, format = scan.format, case = CaseAnswer.of(scan.alsoIncludes))
        }
        addSheet = next
    }

    private fun closeAddSheet() {
        releasesJob?.cancel()
        releasesJob = null
        addSheet = null
        photos.clear()
    }

    /**
     * Reads the title's releases into the open sheet. None (or a 404) skips the step; after a
     * pick that moved, that says the user now chooses the format. A failure offers "Try Again".
     */
    private fun loadReleases(): Job {
        releasesJob?.cancel()
        return viewModelScope.launch {
            val read = try {
                Result.success(barcodeService.titleReleases(flyksId))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            val sheet = addSheet ?: return@launch
            if (sheet.releases != ReleaseList.Loading) return@launch
            addSheet = read.fold(
                onSuccess = { releases ->
                    if (releases.isEmpty()) {
                        sheet.copy(releases = null, choice = null, releaseNotice = sheet.releaseNotice?.let { AddToLibraryState.RELEASE_GONE_NOTICE })
                    } else {
                        sheet.copy(releases = ReleaseList.Loaded(releases))
                    }
                },
                onFailure = { sheet.copy(releases = ReleaseList.Failed) },
            )
        }.also { releasesJob = it }
    }

    /** The tags' labels, once per run; without them a tag reads as its humanized name. */
    private fun loadTagLabels() {
        if (tagLabels.isNotEmpty()) return
        viewModelScope.launch {
            tagStore.tags()
            tagLabels = tagStore.labels
        }
    }

    private suspend fun fetchItem(): Result<MediaItemImpl> =
        try {
            Result.success(assetService.fetchMediaItem(flyksId, source))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    private fun adoptOwnership(fetched: MediaItemImpl) {
        if (!changedSinceOpen && fetched.ownedCopies != null) ownedCopies = fetched.ownedCopies
    }

    /**
     * The row's `backdropUrl` shows at once; the title's own answer wins when it differs (CLI-24).
     * An admin's pin (EP-A096) reaches that answer at once, but a cached list page only within
     * 12 hours. A failed fetch keeps the row's.
     */
    private fun adoptBackdrop(fetched: MediaItemImpl) {
        val shown = item ?: return
        if (fetched.backdropUrl != shown.backdropUrl) item = shown.copy(backdropUrl = fetched.backdropUrl)
    }

    private fun show(fetched: Result<MediaItemImpl>) {
        if (item != null) return
        fetched
            .onSuccess {
                item = it
                adoptOwnership(it)
                loadSeasons()
            }
            .onFailure { loadError = it.userFacingMessage }
    }

    // A failure leaves the list empty, and the sheet says "Season list unavailable", as on iOS.
    private fun loadSeasons() {
        if (item?.mediaType != MediaType.TV) return
        viewModelScope.launch {
            seasonsLoading = true
            seasons = try {
                assetService.fetchSeasons(flyksId, source)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            seasonsLoading = false
        }
    }
}

/** "Season 2", "Seasons 1, 3". */
internal fun seasonList(seasons: List<Int>): String {
    val sorted = seasons.sorted()
    return if (sorted.size == 1) "Season ${sorted.single()}" else "Seasons ${sorted.joinToString(", ")}"
}
