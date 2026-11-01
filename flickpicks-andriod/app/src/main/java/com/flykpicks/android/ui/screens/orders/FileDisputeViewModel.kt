package com.flykpicks.android.ui.screens.orders

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.flykpicks.android.api.userFacingMessage
import com.flykpicks.android.model.enums.DisputeReason
import com.flykpicks.android.model.enums.OrderStatus
import com.flykpicks.android.model.enums.ResolutionType
import com.flykpicks.android.model.profile.OrderDTO
import com.flykpicks.android.model.profile.OrderDetailDTO
import com.flykpicks.android.service.OrderService
import com.flykpicks.android.store.DisputeFilings
import com.flykpicks.android.ui.components.ToastStore
import com.flykpicks.android.ui.navigation.NavRoutes
import com.flykpicks.android.util.PagedList
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * File a Dispute (iOS `FileDisputeView`, open question Q5): the order, a reason, a description of
 * at least 20 characters and the resolution wanted. Opened from an order's "File Dispute", it's
 * for that order; from the dispute list, the user picks one of their delivered orders (iOS's rule:
 * "Only delivered orders can be disputed"). Once filed, the screen opens the new dispute.
 *
 * Actions return their [Job] so tests can wait for them; the UI ignores it.
 */
@HiltViewModel
class FileDisputeViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val orders: OrderService,
    private val filings: DisputeFilings,
    private val toasts: ToastStore,
) : ViewModel() {

    /** The order this was opened from; null when the user picks one. */
    val fixedOrderId: String? = savedStateHandle[NavRoutes.ARG_ORDER_ID]

    /** The order it was opened from, fetched so it shows after process death too. */
    var fixedOrder by mutableStateOf<OrderDetailDTO?>(null)
        private set

    var isLoadingFixedOrder by mutableStateOf(false)
        private set

    var fixedOrderError by mutableStateOf<String?>(null)
        private set

    /** Delivered orders to pick from, when no order was given. iOS asks for 50 and stops there. */
    val eligibleOrders = PagedList(viewModelScope, OrderDTO::id) { page ->
        orders.fetchOrders(type = null, status = OrderStatus.DELIVERED, page = page, limit = PICKER_PAGE_SIZE)
    }

    var selectedOrderId by mutableStateOf(fixedOrderId)
        private set

    // Compose state rather than a StateFlow so typing stays synchronous.
    var reason by mutableStateOf(DisputeReason.NOT_AS_DESCRIBED)
    var description by mutableStateOf("")
    var resolution by mutableStateOf(ResolutionType.FULL_REFUND)

    var isSubmitting by mutableStateOf(false)
        private set

    var submitError by mutableStateOf<String?>(null)
        private set

    /** The new dispute, once filed; the screen opens it. */
    var filedDisputeId by mutableStateOf<String?>(null)
        private set

    /** Counted trimmed, as iOS does; that's also what's sent. */
    val descriptionLength: Int get() = description.trim().length

    val isDescriptionValid: Boolean get() = descriptionLength >= MIN_DESCRIPTION_LENGTH

    val canSubmit: Boolean
        get() = selectedOrderId != null && isDescriptionValid && !isSubmitting && filedDisputeId == null

    init {
        if (fixedOrderId != null) loadFixedOrder(fixedOrderId) else eligibleOrders.reset()
    }

    /** Try Again after the orders couldn't be fetched. */
    fun retry(): Job = fixedOrderId?.let(::loadFixedOrder) ?: eligibleOrders.refresh()

    fun loadMoreOrders(): Job? = eligibleOrders.loadMore()

    fun selectOrder(id: String) {
        if (fixedOrderId == null && !isSubmitting) selectedOrderId = id
    }

    fun submit(): Job? {
        val orderId = selectedOrderId
        if (orderId == null || !canSubmit) return null
        isSubmitting = true
        submitError = null
        return viewModelScope.launch {
            try {
                filedDisputeId = filings.file(orderId, reason, description.trim(), resolution).id
                toasts.show("Dispute filed")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                submitError = e.userFacingMessage
            } finally {
                isSubmitting = false
            }
        }
    }

    private fun loadFixedOrder(id: String): Job {
        isLoadingFixedOrder = true
        fixedOrderError = null
        return viewModelScope.launch {
            try {
                fixedOrder = orders.fetchOrderDetail(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fixedOrderError = e.userFacingMessage
            } finally {
                isLoadingFixedOrder = false
            }
        }
    }

    companion object {
        const val MIN_DESCRIPTION_LENGTH = 20
        private const val PICKER_PAGE_SIZE = 50
    }
}
