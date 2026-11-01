package com.flykpicks.android.ui.screens.orders

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.flykpicks.android.api.userFacingMessage
import com.flykpicks.android.model.enums.OrderType
import com.flykpicks.android.model.profile.OrderDTO
import com.flykpicks.android.model.profile.OrderDetailDTO
import com.flykpicks.android.service.OrderService
import com.flykpicks.android.ui.components.ToastStore
import com.flykpicks.android.ui.navigation.NavRoutes
import com.flykpicks.android.util.PagedList
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Orders & Rentals (blueprint §10.18, iOS `OrderHistoryView`): the buyer's purchases or rentals, a
 * page at a time. iOS has these two tabs and no status filter; the server filters by one status
 * at a time, so the blueprint's "Active" and "Completed" can't be asked for.
 *
 * Actions return their [Job] so tests can wait for them; the UI ignores it.
 */
@HiltViewModel
class OrderHistoryViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val service: OrderService,
) : ViewModel() {

    val types: List<OrderType> = listOf(OrderType.SALE, OrderType.RENTAL)

    /** The tab showing; kept through process death. */
    var selectedType by mutableStateOf(savedStateHandle.get<String>(KEY_TYPE)?.let(OrderType::valueOf) ?: OrderType.SALE)
        private set

    val orders = PagedList(viewModelScope, OrderDTO::id) { page -> service.fetchOrders(selectedType, null, page) }

    init {
        orders.reset()
    }

    fun select(type: OrderType): Job? {
        if (type == selectedType) return null
        selectedType = type
        savedStateHandle[KEY_TYPE] = type.name
        return orders.reset()
    }

    fun refresh(): Job = orders.refresh()

    fun loadMore(): Job? = orders.loadMore()

    private companion object {
        const val KEY_TYPE = "orderType"
    }
}

/**
 * One order (blueprint §10.19, iOS `OrderDetailView`): the item, price breakdown, people, tracking,
 * timeline and a rental's dates, and "File Dispute" on a delivered order.
 *
 * Not ported: "Extend Rental". The backend has no rental routes, so iOS's extension always fails
 * (ios-gaps.md G58).
 */
@HiltViewModel
class OrderDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val service: OrderService,
    private val toasts: ToastStore,
) : ViewModel() {

    val orderId: String = checkNotNull(savedStateHandle[NavRoutes.ARG_ORDER_ID])

    var order by mutableStateOf<OrderDetailDTO?>(null)
        private set

    var isLoading by mutableStateOf(true)
        private set

    /** Why the order couldn't be shown. */
    var errorMessage by mutableStateOf<String?>(null)
        private set

    init {
        load()
    }

    fun load(): Job = viewModelScope.launch {
        isLoading = true
        errorMessage = null
        try {
            order = service.fetchOrderDetail(orderId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorMessage = e.userFacingMessage
        }
        isLoading = false
    }

    /** The screen copied the tracking number where Android doesn't confirm a copy itself (before 13). */
    fun showTrackingCopied() {
        toasts.show("Tracking number copied")
    }
}
