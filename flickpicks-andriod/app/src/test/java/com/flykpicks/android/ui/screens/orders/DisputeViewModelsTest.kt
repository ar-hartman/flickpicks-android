package com.flykpicks.android.ui.screens.orders

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.flykpicks.android.model.enums.DisputeReason
import com.flykpicks.android.model.enums.DisputeStatus
import com.flykpicks.android.model.enums.ResolutionType
import com.flykpicks.android.service.DisputeService
import com.flykpicks.android.service.OrderService
import com.flykpicks.android.store.DisputeFilings
import com.flykpicks.android.testing.DISPUTES_PATH
import com.flykpicks.android.testing.FILE_DISPUTE_PATH
import com.flykpicks.android.testing.ORDERS_PATH
import com.flykpicks.android.testing.Routes
import com.flykpicks.android.testing.SERVER_FAILURE
import com.flykpicks.android.testing.TestNetwork
import com.flykpicks.android.testing.disputeDetailJson
import com.flykpicks.android.testing.disputeJson
import com.flykpicks.android.testing.disputePath
import com.flykpicks.android.testing.errorJson
import com.flykpicks.android.testing.eventually
import com.flykpicks.android.testing.json
import com.flykpicks.android.testing.orderDetailJson
import com.flykpicks.android.testing.orderJson
import com.flykpicks.android.testing.orderPath
import com.flykpicks.android.testing.pageJson
import com.flykpicks.android.testing.status
import com.flykpicks.android.ui.components.ToastMessage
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

/** Disputes: the list, a dispute, and filing one, against the production stack and the backend's shapes. */
@OptIn(ExperimentalCoroutinesApi::class)
class DisputeViewModelsTest {

    private lateinit var server: MockWebServer
    private lateinit var net: TestNetwork
    private lateinit var filings: DisputeFilings
    private val routes = Routes()
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val toasts = ToastStore(appScope)

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        server = MockWebServer().apply { dispatcher = routes; start() }
        net = TestNetwork(server).apply { signIn() }
        filings = DisputeFilings(DisputeService(net.api()), appScope)
    }

    @After
    fun tearDown() {
        appScope.cancel()
        server.close()
        Dispatchers.resetMain()
    }

    private fun Job?.await() = runBlocking { checkNotNull(this@await).join() }

    private fun list(saved: Map<String, Any?> = emptyMap()) =
        DisputeListViewModel(SavedStateHandle(saved), DisputeService(net.api()), filings).apply {
            eventually { disputes.state.hasLoaded || disputes.state.error != null }
        }

    private fun detail(id: String) =
        DisputeDetailViewModel(SavedStateHandle(mapOf(NavRoutes.ARG_DISPUTE_ID to id)), DisputeService(net.api())).apply {
            eventually { !isLoading }
        }

    private fun form(orderId: String? = null) = FileDisputeViewModel(
        SavedStateHandle(if (orderId != null) mapOf(NavRoutes.ARG_ORDER_ID to orderId) else emptyMap()),
        OrderService(net.api()),
        filings,
        toasts,
    )

    /** A form for a picked order, filled in and ready to submit. */
    private fun readyForm(): FileDisputeViewModel {
        routes.on(ORDERS_PATH, json(pageJson(orderJson("o1"), orderJson("o2"))))
        return form().apply {
            eventually { eligibleOrders.state.hasLoaded }
            selectOrder("o2")
            reason = DisputeReason.NEVER_RECEIVED
            resolution = ResolutionType.RETURN_AND_REFUND
            description = "  The tracking says delivered but nothing came.  "
        }
    }

    private val DisputeListViewModel.ids get() = disputes.state.items.map { it.id }

    private fun query(path: String, index: Int, name: String) = routes.requestsTo(path)[index].url.queryParameter(name)

    // MARK: List

    @Test
    fun opening_listsEveryStatus_andTheServersValuesRead() {
        routes.on(
            DISPUTES_PATH,
            json(pageJson(disputeJson("d1", reason = "NEVER_RECEIVED", status = "UNDER_REVIEW", resolution = "FULL_REFUND"), disputeJson("d2", description = null))),
        )

        val vm = list()

        assertEquals(listOf("d1", "d2"), vm.ids)
        assertNull(vm.selectedStatus)
        assertNull(query(DISPUTES_PATH, 0, "status"))
        assertEquals("1", query(DISPUTES_PATH, 0, "page"))
        val first = vm.disputes.state.items.first()
        assertEquals(DisputeReason.NEVER_RECEIVED, first.disputeReason)
        assertEquals(DisputeStatus.UNDER_REVIEW, first.disputeStatus)
        assertEquals(ResolutionType.FULL_REFUND, first.resolutionType)
        assertNull(vm.disputes.state.items[1].description)
    }

    @Test
    fun filtering_sendsTheStatusName() {
        routes.on(DISPUTES_PATH, json(pageJson(disputeJson("d1"))), json(pageJson(disputeJson("d2", status = "UNDER_REVIEW"))))
        val vm = list()

        vm.select(DisputeStatus.UNDER_REVIEW).await()

        assertEquals("UNDER_REVIEW", query(DISPUTES_PATH, 1, "status"))
        assertEquals(listOf("d2"), vm.ids)
        assertEquals(listOf(null) + DisputeStatus.entries, vm.statuses)
    }

    @Test
    fun theFilter_survivesProcessDeath() {
        routes.on(DISPUTES_PATH, json(pageJson()))

        val vm = list(mapOf("disputeStatus" to "ESCALATED"))

        assertEquals(DisputeStatus.ESCALATED, vm.selectedStatus)
        assertEquals("ESCALATED", query(DISPUTES_PATH, 0, "status"))
    }

    @Test
    fun theEndOfTheList_loadsTheNextPage() {
        routes.on(
            DISPUTES_PATH,
            json(pageJson(disputeJson("d1"), totalPages = 2)),
            json(pageJson(disputeJson("d2"), page = 2, totalPages = 2)),
        )
        val vm = list()

        vm.loadMore().await()

        assertEquals(listOf("d1", "d2"), vm.ids)
        assertEquals("2", query(DISPUTES_PATH, 1, "page"))
    }

    @Test
    fun filingADispute_reloadsTheListBeneath() {
        routes.on(DISPUTES_PATH, json(pageJson(disputeJson("d1"))), json(pageJson(disputeJson("d1"), disputeJson("d2"))))
        val vm = list()
        routes.on(FILE_DISPUTE_PATH, json(disputeDetailJson("d2"), 201))

        runBlocking { filings.file("o1", DisputeReason.DAMAGED, "Cracked case, disc 2 scratched.", ResolutionType.REPLACEMENT) }

        eventually { vm.ids == listOf("d1", "d2") }
        assertEquals(2, routes.requestsTo(DISPUTES_PATH).size)
    }

    // MARK: Detail

    @Test
    fun aDispute_showsItsMessagesPhotosAndTheOrderAsFiled() {
        routes.on(
            disputePath("d1"),
            json(
                disputeDetailJson(
                    "d1",
                    status = "RESOLVED",
                    photos = """["https://img.example/1.jpg"]""",
                    messages = """[{"id":"m1","senderName":"ada","senderRole":"buyer","content":"Photos attached.","sentAt":null}]""",
                ),
            ),
        )

        val dispute = checkNotNull(detail("d1").dispute)

        assertEquals(DisputeStatus.RESOLVED, dispute.disputeStatus)
        assertEquals(DisputeReason.DAMAGED, dispute.disputeReason)
        assertEquals(ResolutionType.REPLACEMENT, dispute.resolutionType)
        assertEquals(listOf("https://img.example/1.jpg"), dispute.photoUrls)
        assertNull(dispute.messages.single().sentAt)
        assertEquals("Untitled item", dispute.orderSummary?.displayTitle)
        assertEquals(42.0, checkNotNull(dispute.orderSummary).price, 0.0)
    }

    @Test
    fun aDisputeWithoutADescriptionOrOrder_stillShows() {
        routes.on(disputePath("d1"), json(disputeDetailJson("d1", description = null, orderSummary = null)))

        val dispute = checkNotNull(detail("d1").dispute)

        assertNull(dispute.description)
        assertNull(dispute.orderSummary)
    }

    @Test
    fun anotherBuyersOrAMissingDispute_saysItsGone() {
        routes.on(disputePath("d1"), errorJson(404, "not_found", "Dispute not found: d1"))
        routes.on(disputePath("d2"), errorJson(403, "forbidden", "Not your dispute"))

        assertEquals("This dispute is no longer available.", detail("d1").errorMessage)
        assertEquals("This dispute is no longer available.", detail("d2").errorMessage)
    }

    // MARK: Filing

    @Test
    fun picking_listsDeliveredOrdersOnly_ofEitherKind() {
        routes.on(ORDERS_PATH, json(pageJson(orderJson("o1"), orderJson("r1", type = "RENTAL"))))

        val vm = form()
        eventually { vm.eligibleOrders.state.hasLoaded }

        assertEquals(listOf("o1", "r1"), vm.eligibleOrders.state.items.map { it.id })
        assertEquals("DELIVERED", query(ORDERS_PATH, 0, "status"))
        assertNull(query(ORDERS_PATH, 0, "type"))
        assertEquals("50", query(ORDERS_PATH, 0, "limit"))
        assertNull(vm.selectedOrderId)
        assertFalse(vm.canSubmit)
    }

    @Test
    fun fromAnOrder_itsThatOrder_withNothingToPick() {
        routes.on(orderPath("o9"), json(orderDetailJson("o9", title = "Heat")))

        val vm = form(orderId = "o9")
        eventually { !vm.isLoadingFixedOrder }

        assertEquals("Heat", vm.fixedOrder?.displayTitle)
        assertEquals("o9", vm.selectedOrderId)
        vm.selectOrder("other")
        assertEquals("o9", vm.selectedOrderId)
        assertTrue(routes.requestsTo(ORDERS_PATH).isEmpty())
    }

    @Test
    fun anOrderThatCantBeFetched_offersToTryAgain() {
        routes.on(orderPath("o9"), status(500), json(orderDetailJson("o9")))
        val vm = form(orderId = "o9")
        eventually { !vm.isLoadingFixedOrder }
        assertEquals(SERVER_FAILURE, vm.fixedOrderError)

        vm.retry().await()

        assertNull(vm.fixedOrderError)
        assertEquals("o9", vm.fixedOrder?.id)
    }

    @Test
    fun theDescription_needs20Characters_notCountingOuterSpaces() {
        val vm = readyForm()

        vm.description = "   ${"x".repeat(19)}   "
        assertEquals(19, vm.descriptionLength)
        assertFalse(vm.isDescriptionValid)
        assertFalse(vm.canSubmit)
        assertNull(vm.submit())

        vm.description = "x".repeat(20)
        assertTrue(vm.canSubmit)
    }

    @Test
    fun submitting_sendsTheServersValues_trimmed_andOpensTheNewDispute() {
        val vm = readyForm()
        routes.on(FILE_DISPUTE_PATH, json(disputeDetailJson("d7", orderId = "o2"), 201))

        vm.submit().await()

        assertEquals(
            """{"orderId":"o2","reason":"NEVER_RECEIVED","description":"The tracking says delivered but nothing came.","desiredResolution":"RETURN_AND_REFUND"}""",
            routes.bodyOf(FILE_DISPUTE_PATH),
        )
        assertEquals("POST", routes.requestsTo(FILE_DISPUTE_PATH).single().method)
        assertEquals("d7", vm.filedDisputeId)
        assertEquals(ToastMessage("Dispute filed"), toasts.current.value)
        assertEquals(1, filings.count.value)
        assertFalse(vm.canSubmit)
        assertNull(vm.submit())
    }

    @Test
    fun aDoubleTap_filesOnce() {
        val vm = readyForm()
        routes.on(FILE_DISPUTE_PATH, json(disputeDetailJson("d7"), 201))
        val held = routes.hold(FILE_DISPUTE_PATH)

        val first = vm.submit()
        assertTrue(vm.isSubmitting)
        assertNull(vm.submit())
        held.countDown()
        first.await()

        assertEquals(1, routes.requestsTo(FILE_DISPUTE_PATH).size)
    }

    @Test
    fun refusals_sayWhy_andTheFormStaysOpen() {
        val vm = readyForm()
        routes.on(
            FILE_DISPUTE_PATH,
            errorJson(409, "conflict", "A dispute already exists for this order"),
            errorJson(404, "not_found", "Order not found: o2"),
            errorJson(400, "invalid_request", "Invalid reason: x"),
        )

        vm.submit().await()
        assertEquals("This order already has a dispute.", vm.submitError)
        vm.submit().await()
        assertEquals("This order is no longer available.", vm.submitError)
        vm.submit().await()
        assertEquals("Couldn't file the dispute. Please try again.", vm.submitError)

        assertNull(vm.filedDisputeId)
        assertTrue(vm.canSubmit)
        assertEquals(0, filings.count.value)
    }

    @Test
    fun leavingMidFiling_stillFilesIt() {
        val vm = readyForm()
        routes.on(FILE_DISPUTE_PATH, json(disputeDetailJson("d7"), 201))
        val held = routes.hold(FILE_DISPUTE_PATH)
        vm.submit()
        routes.awaitRequests(FILE_DISPUTE_PATH, 1)

        vm.viewModelScope.cancel()
        held.countDown()

        eventually { filings.count.value == 1 }
    }

    @Test
    fun noDeliveredOrders_isEmpty_soNothingCanBeFiled() {
        routes.on(ORDERS_PATH, json(pageJson()))

        val vm = form()
        eventually { vm.eligibleOrders.state.hasLoaded }

        assertTrue(vm.eligibleOrders.state.items.isEmpty())
        assertNull(vm.eligibleOrders.state.error)
        vm.description = "x".repeat(30)
        assertFalse(vm.canSubmit)
    }
}
