package com.flykpicks.android.store

import com.flykpicks.android.api.ApiError
import com.flykpicks.android.api.UserFacingError
import com.flykpicks.android.api.endpoints.FlykSource
import com.flykpicks.android.di.ApplicationScope
import com.flykpicks.android.model.LibraryItemImpl
import com.flykpicks.android.model.LibraryTitleChange
import com.flykpicks.android.model.MediaItemImpl
import com.flykpicks.android.model.enums.ItemCondition
import com.flykpicks.android.model.enums.MediaFormat
import com.flykpicks.android.model.enums.NoLongerOwnedReason
import com.flykpicks.android.service.LibraryService
import com.flykpicks.android.service.LibraryUpdateError
import com.flykpicks.android.service.SubmissionPhotos
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** Blueprint §9.2. One entry in [items] per physical copy. */
data class LibraryState(
    val items: List<LibraryItemImpl> = emptyList(),
    val isLoading: Boolean = false,
    /** Set when the last load failed; [items] keeps what was there before. */
    val errorMessage: String? = null,
    /** True once the server's list has arrived. Tells "not loaded yet" from an empty library. */
    val hasLoaded: Boolean = false,
) {
    fun item(id: String): LibraryItemImpl? = items.firstOrNull { it.id == id }

    /** Every copy of one catalog title: a DVD and a Blu-Ray of the same film are two items. */
    fun items(forTitleId: String): List<LibraryItemImpl> = items.filter { it.titleId == forTitleId }

    /** Whether any copy of the title owns the season. */
    fun isSeasonOwned(seasonNumber: Int, titleId: String): Boolean =
        items.any { it.titleId == titleId && it.ownsSeason(seasonNumber) }
}

/** What a removal did (EP-040). */
enum class RemoveOutcome {
    /** The server took it: the copy is kept as no longer owned (LIB-14). */
    REMOVED,

    /**
     * `409 copy_no_longer_owned`: another device had already removed it. It is dropped from the
     * library as a removal would (CLI-34 (4)), but this removal's reason wasn't recorded.
     */
    ALREADY_GONE,
}

/** Why a removal failed (iOS `LibraryRemoveError`). */
sealed class LibraryRemoveError(detail: String) : Exception(detail), UserFacingError {
    data object CantRemove : LibraryRemoveError("cant_remove") {
        override val userMessage get() = "Couldn't remove this item."
    }

    data object Retryable : LibraryRemoveError("retryable") {
        override val userMessage get() = "Something went wrong. Try again."
    }
}

/**
 * The signed-in user's library (blueprint §9.2, iOS `LibraryStore`), shared by the Library tab
 * and, from Phase 6, the Discover tab.
 *
 * Removing or editing a copy shows at once and is undone if the server refuses it. The change is
 * kept as a pending edit on top of the server's last list rather than as a saved copy of the
 * list to restore, so a load or a second change landing in between can't bring back stale data.
 * A change the server accepts answers only the title it touched (DEC-40), whose copies replace
 * that title's in the list; the rest of the list stays as the last load left it.
 *
 * Requests run in the application scope: a screen that goes away mid-request can't leave a
 * change half applied.
 */
@Singleton
class LibraryStore @Inject constructor(
    private val libraryService: LibraryService,
    private val genreStore: GenreStore,
    @ApplicationScope private val scope: CoroutineScope,
) : PerUserState {

    private val _state = MutableStateFlow(LibraryState())
    val state: StateFlow<LibraryState> = _state.asStateFlow()

    private val _changes = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Emits after every change the server accepted (iOS `onDidChangeLibrary`). */
    val changes: SharedFlow<Unit> = _changes.asSharedFlow()

    private val _titleUpdates = MutableSharedFlow<LibraryTitleChange>(extraBufferCapacity = 64)

    /**
     * Each title whose copies the server has just told the app: a change it accepted, or a read
     * with [refreshTitle] (CLI-59). A screen showing one title can follow it here without the
     * whole library loaded. A full [load] isn't sent here.
     */
    val titleUpdates: SharedFlow<LibraryTitleChange> = _titleUpdates.asSharedFlow()

    // Guarded by `lock`.
    private val lock = Any()
    private var serverItems: List<LibraryItemImpl> = emptyList()
    private var pendingEdits: List<PendingEdit> = emptyList()

    /**
     * The changes the server accepted while a load was in flight, in order; null when no load is.
     * The load may have read the library before any of them, so they are applied again on top of
     * what it brings.
     */
    private var changesDuringLoad: MutableList<LibraryTitleChange>? = null

    /**
     * How many changes the server has accepted per title this session. A [refreshTitle] that one
     * of them overtakes may have read the title before it, so its answer is dropped.
     */
    private val acceptedChanges = HashMap<String, Int>()

    /** Counts [reset]s. A result that belongs to an earlier session is dropped. */
    private var session = 0
    private var loadJob: Job? = null

    /**
     * Fetches the library. On failure the current items stay and [LibraryState.errorMessage] is
     * set. Callers arriving while a fetch is in flight wait for it instead of starting another.
     */
    suspend fun load() {
        val job = synchronized(lock) {
            loadJob?.takeIf { it.isActive } ?: run {
                val startedIn = session
                scope.launch { performLoad(startedIn) }.also { loadJob = it }
            }
        }
        job.join()
    }

    private suspend fun performLoad(session: Int) {
        synchronized(lock) {
            if (session != this.session) return
            changesDuringLoad = mutableListOf()
            _state.update { it.copy(isLoading = true, errorMessage = null) }
        }
        val result = try {
            // Genre names are filled in as titles are mapped, so the table has to be there first.
            genreStore.loadIfNeeded()
            Result.success(libraryService.fetchLibrary())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
        synchronized(lock) {
            if (session != this.session) return
            val changes = changesDuringLoad.orEmpty()
            changesDuringLoad = null
            val error = result.exceptionOrNull()
            if (error == null) {
                // Applying a change the read already saw gives the same list, so this can't lose
                // one the app made. It can undo one made on another device to the same title
                // between that change and the read, until the next load.
                serverItems = changes.fold(result.getOrThrow()) { items, change -> change.applyTo(items) }
                publish { it.copy(isLoading = false, hasLoaded = true) }
            } else {
                val message = if (error is ApiError.NetworkUnavailable) error.userMessage else LOAD_FAILED
                publish { it.copy(isLoading = false, errorMessage = message) }
            }
        }
    }

    /**
     * Shows the new format, case and condition at once; a failure puts the old ones back.
     * [formatRaw] is the format as sent, for a scanned copy whose format goes back as the server
     * gave it. [alsoIncludes] null keeps the copy's other formats (LIB-11).
     */
    suspend fun updateItem(
        itemId: String,
        format: MediaFormat,
        condition: ItemCondition,
        formatRaw: String = format.raw,
        alsoIncludes: List<MediaFormat>? = null,
    ) {
        mutate(PendingEdit.Update(itemId, format, condition, formatRaw, alsoIncludes), copyId = itemId) {
            libraryService.updateItem(itemId, format, condition, formatRaw, alsoIncludes)
        }
    }

    /**
     * The discs gone from the copy's case (EP-041b), the whole set; empty clears it. Shown once
     * the server answers. A copy another device removed is dropped, and the call throws
     * [com.flykpicks.android.service.LibraryUpdateError.CopyNoLongerOwned], as every by-copy
     * change here does.
     */
    suspend fun updateMissingFormats(itemId: String, missing: List<MediaFormat>) {
        mutate(edit = null, copyId = itemId) { libraryService.updateMissingFormats(itemId, missing) }
    }

    /**
     * Brings back a copy the user removed (EP-040a): the server's answer is its title with the
     * copy among the owned ones, put in place like any change. A copy another device restored
     * first throws [com.flykpicks.android.service.LibraryRestoreError.AlreadyRestored] and
     * changes nothing; [load] brings it.
     */
    suspend fun restoreItem(itemId: String) {
        mutate(edit = null) { libraryService.restoreItem(itemId) }
    }

    /**
     * Hides the copy at once; a failure brings it back and throws a [LibraryRemoveError].
     * [itemId] is [LibraryItemImpl.id] (one copy), not the title id. [reason] is the owner's
     * answer to "Why is it leaving?" (LIB-14), null when skipped. A copy another device already
     * removed stays gone: [RemoveOutcome.ALREADY_GONE].
     */
    suspend fun removeItem(itemId: String, reason: NoLongerOwnedReason? = null): RemoveOutcome {
        try {
            mutate(PendingEdit.Remove(itemId), copyId = itemId) { libraryService.removeItem(itemId, reason) }
            return RemoveOutcome.REMOVED
        } catch (e: CancellationException) {
            throw e
        } catch (e: LibraryUpdateError.CopyNoLongerOwned) {
            return RemoveOutcome.ALREADY_GONE
        } catch (e: ApiError.Http) {
            throw if (e.status == 400) LibraryRemoveError.CantRemove else LibraryRemoveError.Retryable
        } catch (e: Exception) {
            throw LibraryRemoveError.Retryable
        }
    }

    /**
     * Never pass an empty [ownedSeasons]: to drop a copy's last season, [removeItem] the copy.
     * [selectAllSeasons] gives the copy every season the catalog lists.
     */
    suspend fun updateOwnedSeasons(itemId: String, ownedSeasons: List<Int>?, selectAllSeasons: Boolean) {
        mutate(edit = null, copyId = itemId) { libraryService.updateOwnedSeasons(itemId, ownedSeasons, selectAllSeasons) }
    }

    /** One add (EP-039): see [LibraryService.addMediaItem] for what each piece means. */
    suspend fun addFromSearchItem(
        item: MediaItemImpl,
        format: MediaFormat,
        condition: ItemCondition,
        ownedSeasons: List<Int>? = null,
        selectAllSeasons: Boolean = false,
        alsoIncludes: List<MediaFormat>? = null,
        upc: String? = null,
        mediaReleaseId: String? = null,
        photos: SubmissionPhotos? = null,
    ) {
        mutate(edit = null) {
            libraryService.addMediaItem(item.flyksId, format, condition, ownedSeasons, selectAllSeasons, alsoIncludes, upc, mediaReleaseId, photos)
        }
    }

    /**
     * Reads every copy of one title from the server and puts them in place of the ones held
     * (CLI-59), dropping the title when none is owned. The library doesn't have to be loaded.
     *
     * The server counts the read as the title's view from the library (DEC-19), so the library's
     * title screen calls this once per open. It runs in the application scope, so a screen closed
     * at once still sends it. A failure throws and leaves the copies held as they were.
     *
     * Returns the change the read made, or null when it was dropped: a change to the title that
     * the server accepted while the read was in flight is at least as new. [source] is the title
     * screen's `X-Flyk-Source`: where it was opened from.
     */
    suspend fun refreshTitle(titleId: String, source: String = FlykSource.LIBRARY_DETAIL): LibraryTitleChange? =
        scope.async {
            val (session, changesBefore) = synchronized(lock) { session to acceptedChanges[titleId] }
            // As for a load: genre names are filled in as the title is mapped.
            genreStore.loadIfNeeded()
            val change = libraryService.fetchTitle(titleId, source)
            val applied = synchronized(lock) {
                if (session != this@LibraryStore.session || acceptedChanges[titleId] != changesBefore) return@synchronized false
                serverItems = change.applyTo(serverItems)
                changesDuringLoad?.add(change)
                publish()
                true
            }
            if (applied) change.also { _titleUpdates.tryEmit(it) } else null
        }.await()

    override fun reset() {
        synchronized(lock) {
            session++
            loadJob?.cancel()
            loadJob = null
            changesDuringLoad = null
            acceptedChanges.clear()
            serverItems = emptyList()
            pendingEdits = emptyList()
            _state.value = LibraryState()
        }
    }

    /**
     * Sends [request], whose result is the one title it changed. [edit], if any, is shown while
     * the request is in flight; dropping it on failure is the rollback.
     *
     * [copyId] is the copy a by-copy change names. When the server says another device removed
     * it ([LibraryUpdateError.CopyNoLongerOwned], LIB-14), the copy leaves the library as a change
     * would, so a load in flight can't bring it back, and the error is still thrown.
     *
     * The answer isn't the library, so it doesn't make the library loaded or clear a failed
     * load's message: a change made before the first load leaves only that title in [state].
     */
    private suspend fun mutate(edit: PendingEdit?, copyId: String? = null, request: suspend () -> LibraryTitleChange) {
        scope.async {
            val session = synchronized(lock) {
                if (edit != null) {
                    pendingEdits = pendingEdits + edit
                    publish()
                }
                session
            }
            val change = try {
                request()
            } catch (e: Throwable) {
                val dropped = synchronized(lock) {
                    if (session != this@LibraryStore.session) return@synchronized null
                    if (edit != null) pendingEdits = pendingEdits - edit
                    val gone = if (e is LibraryUpdateError.CopyNoLongerOwned && copyId != null) withoutCopy(copyId) else null
                    gone?.let(::acceptLocked)
                    publish()
                    gone
                }
                if (dropped != null) {
                    _changes.tryEmit(Unit)
                    _titleUpdates.tryEmit(dropped)
                }
                throw e
            }
            val applied = synchronized(lock) {
                if (session != this@LibraryStore.session) return@synchronized false
                acceptLocked(change)
                if (edit != null) pendingEdits = pendingEdits - edit
                publish()
                true
            }
            if (applied) {
                _changes.tryEmit(Unit)
                _titleUpdates.tryEmit(change)
            }
        }.await()
    }

    /** Call with [lock] held. Puts a change the server accepted into the list. */
    private fun acceptLocked(change: LibraryTitleChange) {
        serverItems = change.applyTo(serverItems)
        changesDuringLoad?.add(change)
        acceptedChanges[change.titleId] = (acceptedChanges[change.titleId] ?: 0) + 1
    }

    /**
     * Call with [lock] held. The change of [copyId] leaving its title, the title's other copies as
     * held; null when the copy isn't held.
     */
    private fun withoutCopy(copyId: String): LibraryTitleChange? {
        val titleId = serverItems.firstOrNull { it.id == copyId }?.titleId ?: return null
        return LibraryTitleChange(titleId, serverItems.filter { it.titleId == titleId && it.id != copyId })
    }

    /** Call with [lock] held. */
    private inline fun publish(change: (LibraryState) -> LibraryState = { it }) {
        val items = pendingEdits.fold(serverItems) { items, edit -> edit.applyTo(items) }
        _state.update { change(it).copy(items = items) }
    }

    private sealed interface PendingEdit {
        fun applyTo(items: List<LibraryItemImpl>): List<LibraryItemImpl>

        data class Remove(val itemId: String) : PendingEdit {
            override fun applyTo(items: List<LibraryItemImpl>) = items.filterNot { it.id == itemId }
        }

        /**
         * The copy as sent: [formatRaw] too, since the copy's rows name its case from it. Null
         * [alsoIncludes] leaves the copy's other formats as they are.
         */
        data class Update(
            val itemId: String,
            val format: MediaFormat,
            val condition: ItemCondition,
            val formatRaw: String = format.raw,
            val alsoIncludes: List<MediaFormat>? = null,
        ) : PendingEdit {
            override fun applyTo(items: List<LibraryItemImpl>) =
                items.map {
                    if (it.id != itemId) it
                    else it.copy(format = format, formatRaw = formatRaw, condition = condition, alsoIncludes = alsoIncludes ?: it.alsoIncludes)
                }
        }
    }

    private companion object {
        const val LOAD_FAILED = "Couldn't load your library. Please try again."
    }
}
