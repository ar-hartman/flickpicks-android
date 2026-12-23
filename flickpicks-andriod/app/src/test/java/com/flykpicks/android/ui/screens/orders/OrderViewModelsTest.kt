package com.flykpicks.android.ui.screens.orders

import androidx.lifecycle.SavedStateHandle
import com.flykpicks.android.model.enums.ItemCondition
import com.flykpicks.android.model.enums.MediaFormat
import com.flykpicks.android.model.enums.OrderStatus
import com.flykpicks.android.model.enums.OrderType
import com.flykpicks.android.service.OrderService
import com.flykpicks.android.testing.ORDERS_PATH
import com.flykpicks.android.testing.Routes
import com.flykpicks.android.testing.SERVER_FAILURE
import com.flykpicks.android.testing.TestNetwork
import com.flykpicks.android.testing.errorJson
import com.flykpicks.android.testing.eventually
import com.flykpicks.android.testing.json
import com.flykpicks.android.testing.orderDetailJson
import com.flykpicks.android.testing.orderJson
import com.flykpicks.android.testing.orderPath
import com.flykpicks.android.testing.pageJson
import com.flykpicks.android.testing.status
import com.flykpicks.android.ui.components.ToastStore
import com.flykpicks.android.ui.navigation.NavRoutes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Orders & Rentals and Order Detail, against the production stack and the backend's shapes. */
@OptIn(ExperimentalCoroutinesApi::class)
class OrderViewModelsTest {

    private lateinit var server: MockWebServer
    private lateinit var net: TestNetwork
    private val routes = Routes()
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        server = MockWebServer().apply { dispatcher = routes; start() }
        net = TestNetwork(server).apply { signIn() }
    }

    @After
    fun tearDown() {
        appScope.cancel()
        server.close()
        Dispatchers.resetMain()
    }

    private fun Job?.await() = runBlocking { checkNotNull(this@await).join() }

    private fun history(saved: Map<String, Any?> = emptyMap()) =
        OrderHistoryViewModel(SavedStateHandle(saved), OrderService(net.api()))

    private fun OrderHistoryViewModel.loaded() = apply { eventually { orders.state.hasLoaded || orders.state.error != null } }

    private fun detail(id: String) =
        OrderDetailViewModel(SavedStateHandle(mapOf(NavRoutes.ARG_ORDER_ID to id)), OrderService(net.api()), ToastStore(appScope))

    private val OrderHistoryViewModel.ids get() = orders.state.items.map { it.id }

    private fun query(index: Int, name: String) = routes.requestsTo(ORDERS_PATH)[index].url.queryParameter(name)

    // MARK: History

    @Test
    fun opening_listsPurchases_bySale() {
        routes.on(ORDERS_PATH, json(pageJson(orderJson("o1"), orderJson("o2"))))

        val vm = history().loaded()

        assertEquals(OrderType.SALE, vm.selectedType)
        assertEquals(listOf("o1", "o2"), vm.ids)
        assertEquals("SALE", query(0, "type"))
        assertEquals("1", query(0, "page"))
        assertEquals("20", query(0, "limit"))
        assertNull(query(0, "status"))
    }

    @Test
    fun theServersValues_read_andAnOrderWithoutATitleStillShows() {
        routes.on(
            ORDERS_PATH,
            json(pageJson(orderJson("o1", status = "PENDING_PAYMENT", format = "FOUR_K_ULTRA_HD"), orderJson("o2", status = "PAYMENT_RECEIVED", format = null, title = "Heat"))),
        )

        val (first, second) = history().loaded().orders.state.items

        assertEquals(OrderStatus.PENDING_PAYMENT, first.orderStatus)
        assertEquals(OrderType.SALE, first.orderType)
        assertEquals(MediaFormat.UHD_4K, first.formatEnum)
        assertEquals("Untitled item", first.displayTitle)
        assertEquals(OrderStatus.PAYMENT_RECEIVED, second.orderStatus)
        assertNull(second.formatEnum)
        assertEquals("Heat", second.displayTitle)
    }

    @Test
    fun rentals_filterByRental() {
        routes.on(ORDERS_PATH, json(pageJson(orderJson("o1"))), json(pageJson(orderJson("r1", type = "RENTAL"))))
        val vm = history().loaded()

        vm.select(OrderType.RENTAL).await()

        assertEquals(listOf("r1"), vm.ids)
        assertEquals("RENTAL", query(1, "type"))
        assertEquals(OrderType.RENTAL, vm.orders.state.items.single().orderType)
        assertNull(vm.select(OrderType.RENTAL))
    }

    @Test
    fun switchingTabs_midLoad_showsOnlyTheNewTab() {
        routes.on(ORDERS_PATH, json(pageJson(orderJson("o1"))), json(pageJson(orderJson("r1", type = "RENTAL"))))
        val held = routes.hold(ORDERS_PATH)
        val vm = history()
        routes.awaitRequests(ORDERS_PATH, 1)

        vm.select(OrderType.RENTAL).await()
        held.countDown()

        assertEquals(listOf("r1"), vm.ids)
        assertFalse(vm.orders.state.isLoading)
    }

    @Test
    fun theTab_survivesProcessDeath() {
        routes.on(ORDERS_PATH, json(pageJson()))

        val vm = history(mapOf("orderType" to "RENTAL")).loaded()

        assertEquals(OrderType.RENTAL, vm.selectedType)
        assertEquals("RENTAL", query(0, "type"))
    }

    @Test
    fun theEndOfTheList_loadsTheNextPage() {
        routes.on(
            ORDERS_PATH,
            json(pageJson(orderJson("o1"), orderJson("o2"), totalPages = 2)),
            json(pageJson(orderJson("o3"), page = 2, totalPages = 2)),
        )
        val vm = history().loaded()
        assertTrue(vm.orders.state.hasMore)

        vm.loadMore().await()

        assertEquals(listOf("o1", "o2", "o3"), vm.ids)
        assertEquals("2", query(1, "page"))
        assertEquals("SALE", query(1, "type"))
        assertFalse(vm.orders.state.hasMore)
    }

    @Test
    fun noOrders_isEmpty_notAnError() {
        routes.on(ORDERS_PATH, json(pageJson()))

        val state = history().loaded().orders.state

        assertTrue(state.items.isEmpty())
        assertNull(state.error)
        assertFalse(state.hasMore)
    }

    @Test
    fun aFailedLoad_saysWhy_andRefreshTriesAgain() {
        routes.on(ORDERS_PATH, status(500), json(pageJson(orderJson("o1"))))
        val vm = history().loaded()
        assertEquals(SERVER_FAILURE, vm.orders.state.error)

        vm.refresh().await()

        assertEquals(listOf("o1"), vm.ids)
        assertNull(vm.orders.state.error)
    }

    // MARK: Detail

    @Test
    fun anOrder_readsTheServersShape() {
        routes.on(orderPath("o1"), json(orderDetailJson("o1", tracking = "1Z999")))

        val vm = detail("o1")
        eventually { !vm.isLoading }
        val order = checkNotNull(vm.order)

        assertTrue(order.isRental)
        assertEquals(OrderStatus.DELIVERED, order.orderStatus)
        assertEquals(MediaFormat.UHD_4K, order.formatEnum)
        assertEquals(ItemCondition.LIKE_NEW, order.conditionEnum)
        assertEquals(18.0, order.total, 0.0001)
        assertEquals(1.5, checkNotNull(order.lateFeePerDay), 0.0)
        assertNull(order.rentalDueDate)
        assertEquals(listOf("Ordered", "Delivered"), order.timeline.map { it.label })
        assertNull(order.timeline[1].date)
        assertEquals("1Z999", order.trackingNumber)
        assertEquals("Untitled item", order.displayTitle)
    }

    @Test
    fun onlyADeliveredOrder_offersADispute() {
        routes.on(orderPath("o1"), json(orderDetailJson("o1", status = "DELIVERED")))
        routes.on(orderPath("o2"), json(orderDetailJson("o2", status = "SHIPPED", type = "SALE", condition = null)))

        val delivered = detail("o1").also { eventually { !it.isLoading } }
        val shipped = detail("o2").also { eventually { !it.isLoading } }

        assertTrue(checkNotNull(delivered.order).canDispute)
        assertFalse(checkNotNull(shipped.order).canDispute)
        assertFalse(checkNotNull(shipped.order).isRental)
        assertNull(checkNotNull(shipped.order).conditionEnum)
    }

    @Test
    fun aMissingOrder_saysSo_andCanBeTriedAgain() {
        routes.on(orderPath("gone"), errorJson(404, "not_found", "Order not found: gone"), json(orderDetailJson("gone")))

        val vm = detail("gone")
        eventually { !vm.isLoading }
        assertEquals("This order is no longer available.", vm.errorMessage)
        assertNull(vm.order)

        vm.load().await()
        assertNull(vm.errorMessage)
        assertEquals("gone", vm.order?.id)
    }
}
