package com.flykpicks.android.ui.screens.orders

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.SavedStateHandle
import com.flykpicks.android.api.endpoints.DisputeApi
import com.flykpicks.android.api.endpoints.OrderApi
import com.flykpicks.android.model.PaginatedResponse
import com.flykpicks.android.model.enums.DisputeStatus
import com.flykpicks.android.model.enums.OrderType
import com.flykpicks.android.model.profile.CreateOrderRequest
import com.flykpicks.android.model.profile.DisputeDTO
import com.flykpicks.android.model.profile.DisputeDetailDTO
import com.flykpicks.android.model.profile.DisputeMessageDTO
import com.flykpicks.android.model.profile.DisputeOrderSummary
import com.flykpicks.android.model.profile.ExtendRentalRequest
import com.flykpicks.android.model.profile.FileDisputeRequest
import com.flykpicks.android.model.profile.OrderDTO
import com.flykpicks.android.model.profile.OrderDetailDTO
import com.flykpicks.android.model.profile.OrderTimelineEntry
import com.flykpicks.android.model.profile.SendDisputeMessageRequest
import com.flykpicks.android.service.DisputeService
import com.flykpicks.android.service.OrderService
import com.flykpicks.android.store.DisputeFilings
import com.flykpicks.android.ui.components.ToastStore
import com.flykpicks.android.ui.theme.FlykPicksTheme
import com.flykpicks.android.util.PaginatedListState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Locale

/** The order and dispute screens over fixed state, and File a Dispute over fake endpoints. Their logic is in the JVM tests. */
class OrderScreensTest {

    @get:Rule
    val compose = createComposeRule()

    private val calls = mutableListOf<String>()

    @Before
    fun setUp() {
        Locale.setDefault(Locale.US)
    }

    private fun order(id: String, status: String = "SHIPPED", title: String? = null) =
        OrderDTO(id, "SALE", status, title, null, "BLURAY", 18.0, "2026-10-01T18:00:00Z", null)

    private fun showHistory(state: PaginatedListState<OrderDTO>, type: OrderType = OrderType.SALE) {
        compose.setContent {
            FlykPicksTheme {
                OrderHistoryContent(
                    types = listOf(OrderType.SALE, OrderType.RENTAL), selectedType = type, state = state,
                    onSelectType = { calls += "type $it" }, onRefresh = { calls += "refresh" },
                    onLoadMore = { calls += "more" }, onOpen = { calls += "open $it" }, onBack = {},
                )
            }
        }
    }

    private fun detail(status: String = "DELIVERED", type: String = "RENTAL") = OrderDetailDTO(
        id = "o1", type = type, status = status, itemTitle = "Heat", itemThumbnailUrl = null, mediaFormat = "BLURAY",
        condition = "LIKE_NEW", price = 12.0, shippingCost = 4.5, tax = 1.25, fees = 0.25, orderDate = "2026-10-01T18:00:00Z",
        trackingNumber = "1Z999", sellerName = "dale", buyerName = "ada",
        timeline = listOf(OrderTimelineEntry("t1", "Ordered", "2026-10-01T18:00:00Z", isCompleted = true)),
        rentalStartDate = null, rentalDueDate = null, lateFeePerDay = 1.5,
    )

    private fun showDetail(order: OrderDetailDTO) {
        compose.setContent {
            FlykPicksTheme {
                OrderDetailContent(order, onCopyTracking = { calls += "copy $it" }, onFileDispute = { calls += "dispute" })
            }
        }
    }

    // MARK: Orders

    @Test
    fun orders_showTheirStatusFormatAndPrice_andOpen() {
        showHistory(PaginatedListState(items = listOf(order("o1"), order("o2", status = "PENDING_PAYMENT", title = "Heat")), page = 1, totalPages = 1))

        compose.onNodeWithText("Untitled item").assertIsDisplayed()
        compose.onNodeWithText("Shipped").assertIsDisplayed()
        compose.onNodeWithText("Pending Payment").assertIsDisplayed()
        compose.onNodeWithText("Heat").performClick()
        compose.onNodeWithText("Rentals").performClick()

        assertEquals(listOf("open o2", "type ${OrderType.RENTAL}"), calls)
    }

    @Test
    fun noRentals_saysSo() {
        showHistory(PaginatedListState(page = 1, totalPages = 0), type = OrderType.RENTAL)

        compose.onNodeWithText("No rentals yet").assertIsDisplayed()
    }

    @Test
    fun aPageThatFailed_offersToTryAgain() {
        showHistory(PaginatedListState(items = listOf(order("o1")), page = 1, totalPages = 2, loadMoreError = "No internet connection."))

        compose.onNodeWithText("No internet connection.").assertIsDisplayed()
        compose.onNodeWithText("Try Again").performClick()

        assertEquals(listOf("more"), calls)
    }

    @Test
    fun anOrder_showsItsBreakdownRentalAndTimeline_andCanBeDisputed() {
        showDetail(detail())

        compose.onNodeWithText("$18.00").assertIsDisplayed()
        compose.onNodeWithText("Like New").assertIsDisplayed()
        compose.onNodeWithText("Seller").assertIsDisplayed()
        compose.onNodeWithText("Ordered").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Late Fee/Day").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("1Z999").performScrollTo().performClick()
        compose.onNodeWithText("File Dispute").performScrollTo().performClick()

        assertEquals(listOf("copy 1Z999", "dispute"), calls)
    }

    @Test
    fun anUndeliveredPurchase_hasNoRentalDetailsOrDispute() {
        showDetail(detail(status = "SHIPPED", type = "SALE"))

        compose.onNodeWithText("RENTAL DETAILS").assertDoesNotExist()
        compose.onNodeWithText("File Dispute").assertDoesNotExist()
    }

    // MARK: Disputes

    @Test
    fun disputes_showReasonAndStatus_filter_andFile() {
        compose.setContent {
            FlykPicksTheme {
                DisputeListContent(
                    statuses = listOf(null) + DisputeStatus.entries, selectedStatus = null,
                    state = PaginatedListState(
                        items = listOf(DisputeDTO("d1", "3f2a9c1e-77", "NEVER_RECEIVED", null, "UNDER_REVIEW", "FULL_REFUND", "2026-10-09T12:00:00Z", null)),
                        page = 1, totalPages = 1,
                    ),
                    onSelectStatus = { calls += "status $it" }, onRefresh = {}, onLoadMore = {},
                    onOpen = { calls += "open $it" }, onFileDispute = { calls += "file" }, onBack = {},
                )
            }
        }

        compose.onNodeWithText("Order 3f2a9c1e…").assertIsDisplayed()
        compose.onNodeWithText("Item Never Received").performClick()
        compose.onNodeWithText("Escalated").performScrollTo().performClick()
        compose.onNodeWithContentDescription("File New Dispute").performClick()

        assertEquals(listOf("open d1", "status ${DisputeStatus.ESCALATED}", "file"), calls)
    }

    @Test
    fun aDispute_showsTheOrderReasonResolutionAndMessages() {
        compose.setContent {
            FlykPicksTheme {
                DisputeDetailContent(
                    DisputeDetailDTO(
                        id = "d1", orderId = "o1", reason = "DAMAGED", description = "Cracked case.", status = "OPEN",
                        desiredResolution = "RETURN_AND_REFUND", createdAt = "2026-10-09T12:00:00Z", resolvedAt = null,
                        messages = listOf(DisputeMessageDTO("m1", "FlykPicks Support", "admin", "We're looking into it.", null)),
                        orderSummary = DisputeOrderSummary("o1", null, null, 42.0, "2026-10-01T18:00:00Z"),
                    ),
                )
            }
        }

        compose.onNodeWithText("Filed Oct 9, 2026").assertIsDisplayed()
        compose.onNodeWithText("Untitled item").assertIsDisplayed()
        compose.onNodeWithText("$42.00").assertIsDisplayed()
        compose.onNodeWithText("Item Damaged").assertIsDisplayed()
        compose.onNodeWithText("Return & Refund").assertIsDisplayed()
        compose.onNodeWithText("We're looking into it.").performScrollTo().assertIsDisplayed()
    }

    // MARK: Filing

    @Test
    fun filing_needsAnOrderAndTwentyCharacters_thenSendsAndOpensTheDispute() {
        val filed = mutableListOf<FileDisputeRequest>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val viewModel = compose.runOnIdle {
            FileDisputeViewModel(
                SavedStateHandle(),
                OrderService(FakeOrderApi(listOf(order("o1", status = "DELIVERED", title = "Heat")))),
                DisputeFilings(DisputeService(FakeDisputeApi(filed)), scope),
                ToastStore(scope),
            )
        }
        compose.setContent {
            FlykPicksTheme { FileDisputeScreen(viewModel, onFiled = { calls += "filed $it" }, onBack = {}) }
        }

        compose.onNodeWithText("0 / 20 min").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performTextInput("Too short")
        compose.onNodeWithText("Minimum 20 characters required").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performTextInput(" and cracked on arrival.")
        compose.onNodeWithText("Submit Dispute").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(emptyList<FileDisputeRequest>(), filed) }

        compose.onNodeWithText("Heat").performClick()
        compose.onNodeWithText("Submit Dispute").performScrollTo().performClick()

        compose.waitUntil(5_000) { calls.isNotEmpty() }
        assertEquals(listOf(FileDisputeRequest("o1", "NOT_AS_DESCRIBED", "Too short and cracked on arrival.", "FULL_REFUND")), filed)
        assertEquals(listOf("filed d9"), calls)
    }
}

private class FakeOrderApi(private val delivered: List<OrderDTO>) : OrderApi {
    override suspend fun fetchOrders(page: Int, limit: Int, type: String?, status: String?) =
        PaginatedResponse(delivered, page, totalPages = 1, totalItems = delivered.size)

    override suspend fun fetchOrderDetail(id: String): OrderDetailDTO = error("unused")
    override suspend fun createOrder(body: CreateOrderRequest): OrderDTO = error("unused")
    override suspend fun extendRental(id: String, body: ExtendRentalRequest): OrderDTO = error("unused")
}

private class FakeDisputeApi(private val filed: MutableList<FileDisputeRequest>) : DisputeApi {
    override suspend fun fileDispute(body: FileDisputeRequest): DisputeDetailDTO {
        filed += body
        return DisputeDetailDTO("d9", body.orderId, body.reason, body.description, "OPEN", body.desiredResolution, null, null, orderSummary = null)
    }

    override suspend fun fetchDisputes(page: Int, limit: Int, status: String?): PaginatedResponse<DisputeDTO> = error("unused")
    override suspend fun fetchDisputeDetail(id: String): DisputeDetailDTO = error("unused")
    override suspend fun sendMessage(id: String, body: SendDisputeMessageRequest): DisputeMessageDTO = error("unused")
    override suspend fun acceptResolution(id: String) {
        error("unused")
    }

    override suspend fun escalate(id: String) {
        error("unused")
    }
}
