package com.flykpicks.android.ui.screens.orders

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.flykpicks.android.api.userFacingMessage
import com.flykpicks.android.model.enums.DisputeStatus
import com.flykpicks.android.model.profile.DisputeDTO
import com.flykpicks.android.model.profile.DisputeDetailDTO
import com.flykpicks.android.service.DisputeService
import com.flykpicks.android.store.DisputeFilings
import com.flykpicks.android.ui.navigation.NavRoutes
import com.flykpicks.android.util.PagedList
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * The buyer's disputes (blueprint §10.20, iOS `DisputeListView`), a page at a time, filtered by
 * status (iOS's All plus its five statuses). The list reloads when a dispute is filed while it's
 * on the back stack.
 *
 * Actions return their [Job] so tests can wait for them; the UI ignores it.
 */
@HiltViewModel
class DisputeListViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val service: DisputeService,
    filings: DisputeFilings,
) : ViewModel() {

    /** Null is All. */
    val statuses: List<DisputeStatus?> = listOf(null) + DisputeStatus.entries

    /** The filter; kept through process death. */
    var selectedStatus by mutableStateOf(savedStateHandle.get<String>(KEY_STATUS)?.let(DisputeStatus::valueOf))
        private set

    val disputes = PagedList(viewModelScope, DisputeDTO::id) { page -> service.fetchDisputes(selectedStatus, page) }

    init {
        disputes.reset()
        viewModelScope.launch { filings.count.drop(1).collect { disputes.refresh() } }
    }

    fun select(status: DisputeStatus?): Job? {
        if (status == selectedStatus) return null
        selectedStatus = status
        savedStateHandle[KEY_STATUS] = status?.name
        return disputes.reset()
    }

    fun refresh(): Job = disputes.refresh()

    fun loadMore(): Job? = disputes.loadMore()

    private companion object {
        const val KEY_STATUS = "disputeStatus"
    }
}

/**
 * One dispute (blueprint §10.21, iOS `DisputeDetailView`): its status, the order as filed, the
 * reason and description, photos and messages.
 *
 * Read-only: the backend has no message, accept or escalate routes, so iOS's Send Message,
 * Escalate to Support and Accept Resolution always fail and aren't ported (ios-gaps.md G58).
 */
@HiltViewModel
class DisputeDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val service: DisputeService,
) : ViewModel() {

    val disputeId: String = checkNotNull(savedStateHandle[NavRoutes.ARG_DISPUTE_ID])

    var dispute by mutableStateOf<DisputeDetailDTO?>(null)
        private set

    var isLoading by mutableStateOf(true)
        private set

    /** Why the dispute couldn't be shown. */
    var errorMessage by mutableStateOf<String?>(null)
        private set

    init {
        load()
    }

    fun load(): Job = viewModelScope.launch {
        isLoading = true
        errorMessage = null
        try {
            dispute = service.fetchDisputeDetail(disputeId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorMessage = e.userFacingMessage
        }
        isLoading = false
    }
}
