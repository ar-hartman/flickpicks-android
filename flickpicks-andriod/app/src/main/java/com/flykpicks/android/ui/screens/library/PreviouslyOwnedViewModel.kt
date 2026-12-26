package com.flykpicks.android.ui.screens.library

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.flykpicks.android.api.userFacingMessage
import com.flykpicks.android.model.PreviouslyOwnedCopy
import com.flykpicks.android.model.PreviouslyOwnedTitle
import com.flykpicks.android.model.enums.NoLongerOwnedReason
import com.flykpicks.android.service.LibraryRestoreError
import com.flykpicks.android.service.LibraryService
import com.flykpicks.android.store.LibraryStore
import com.flykpicks.android.ui.components.ToastStore
import com.flykpicks.android.util.DateFormatting
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The Previously Owned screen's words (CLI-34 (2)), the same on iOS. */
object PreviouslyOwnedText {
    const val TITLE = "Previously Owned"
    const val RESTORE = "Restore"
    const val RESTORED = "Back in your library"
    const val EMPTY_HEADING = "Nothing here yet"
    const val EMPTY_BODY = "Copies you remove from your library show up here, so you can bring one back."
    const val LOAD_FAILED = "Couldn't load your previously owned copies."

    /** "Sold Dec 3, 2026", "Gave away Dec 3, 2026", or "Removed Dec 3, 2026" for no reason. */
    fun leftLine(copy: PreviouslyOwnedCopy): String {
        val label = copy.reason?.listLabel ?: NoLongerOwnedReason.NO_REASON_LABEL
        val date = copy.noLongerOwnedAt?.let { DateFormatting.displayDate(it) } ?: return label
        return "$label $date"
    }
}

/**
 * The copies the user removed from the library (LIB-14, DEC-39; iOS CLI-34): EP-040b's pages,
 * one entry per title, each copy with Restore (EP-040a). Opening the screen reads the first page;
 * the next is read when the list's end shows.
 *
 * Actions return their [Job] so tests can wait for them; the UI ignores it.
 */
@HiltViewModel
class PreviouslyOwnedViewModel @Inject constructor(
    private val service: LibraryService,
    private val store: LibraryStore,
    private val toastStore: ToastStore,
) : ViewModel() {

    var titles by mutableStateOf<List<PreviouslyOwnedTitle>>(emptyList())
        private set

    /** The first page has arrived: an empty [titles] is "nothing here", not "not read yet". */
    var hasLoaded by mutableStateOf(false)
        private set

    var isLoading by mutableStateOf(false)
        private set

    /** The first page failed; the screen offers Try Again. */
    var loadError by mutableStateOf<String?>(null)
        private set

    /** A later page failed; the list's end offers Try Again. */
    var moreFailed by mutableStateOf(false)
        private set

    var hasMore by mutableStateOf(false)
        private set

    /** The copies whose restore is in flight. */
    var restoring by mutableStateOf<Set<String>>(emptySet())
        private set

    var restoreError by mutableStateOf<String?>(null)
        private set

    private var lastPage = 0
    private var pageJob: Job? = null

    init {
        load()
    }

    /** The first page, in place of what is shown. Also Try Again. */
    fun load(): Job = readPage(1)

    /** The next page, when there is one and no read is in flight. */
    fun loadMore(): Job? = if (hasMore && pageJob?.isActive != true && loadError == null) readPage(lastPage + 1) else null

    private fun readPage(page: Int): Job = viewModelScope.launch {
        isLoading = true
        if (page == 1) loadError = null
        moreFailed = false
        try {
            val read = service.fetchPreviouslyOwned(page)
            if (page == 1) {
                titles = read.titles
            } else {
                // A title that moved between pages since the last read is shown once.
                val shown = titles.mapTo(HashSet()) { it.titleId }
                titles = titles + read.titles.filter { it.titleId !in shown }
            }
            lastPage = page
            hasMore = read.hasMore
            hasLoaded = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (page == 1) loadError = PreviouslyOwnedText.LOAD_FAILED else moreFailed = true
        } finally {
            isLoading = false
        }
    }.also { pageJob = it }

    /**
     * Brings [copy] back into the library (EP-040a), whose answer the library takes as any
     * change's. The copy leaves this list. One another device restored first leaves it too, and
     * the library is read again (EP-043, which counts no view) to bring it.
     */
    fun restore(copy: PreviouslyOwnedCopy): Job? {
        val id = copy.item.id
        if (id in restoring) return null
        restoring = restoring + id
        restoreError = null
        return viewModelScope.launch {
            try {
                store.restoreItem(id)
                drop(id)
                toastStore.show(PreviouslyOwnedText.RESTORED)
            } catch (e: CancellationException) {
                throw e
            } catch (e: LibraryRestoreError.AlreadyRestored) {
                drop(id)
                toastStore.show(e.userMessage)
                store.load()
            } catch (e: Exception) {
                restoreError = e.userFacingMessage
            } finally {
                restoring = restoring - id
            }
        }
    }

    fun dismissRestoreError() {
        restoreError = null
    }

    /** The copy off the list, and its title when it was the title's last here. */
    private fun drop(copyId: String) {
        titles = titles.mapNotNull { title ->
            val left = title.copies.filterNot { it.item.id == copyId }
            if (left.isEmpty()) null else title.copy(copies = left)
        }
    }
}
