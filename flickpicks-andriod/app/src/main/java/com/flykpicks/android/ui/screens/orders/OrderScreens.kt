package com.flykpicks.android.ui.screens.orders

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Feedback
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LocalShipping
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.flykpicks.android.model.enums.OrderType
import com.flykpicks.android.model.profile.OrderDTO
import com.flykpicks.android.model.profile.OrderDetailDTO
import com.flykpicks.android.model.profile.OrderTimelineEntry
import com.flykpicks.android.ui.components.CenteredSpinner
import com.flykpicks.android.ui.components.QuietNotice
import com.flykpicks.android.ui.components.DecoTopBar
import com.flykpicks.android.ui.components.ErrorBanner
import com.flykpicks.android.ui.components.GroupedDivider
import com.flykpicks.android.ui.components.LoadErrorNotice
import com.flykpicks.android.ui.components.LoadMoreFooter
import com.flykpicks.android.ui.components.SegmentedPicker
import com.flykpicks.android.ui.components.StatusBadge
import com.flykpicks.android.ui.screens.library.formatUsd
import com.flykpicks.android.ui.theme.FlykColors
import com.flykpicks.android.ui.theme.FlykPicksTheme
import com.flykpicks.android.ui.theme.FlykType
import com.flykpicks.android.util.DateFormatting
import com.flykpicks.android.util.PaginatedListState

// MARK: Order history

/** Orders & Rentals (blueprint §10.18, iOS `OrderHistoryView`). [onOpen] takes the order's id. */
@Composable
fun OrderHistoryScreen(viewModel: OrderHistoryViewModel, onOpen: (String) -> Unit, onBack: () -> Unit) {
    OrderHistoryContent(
        types = viewModel.types,
        selectedType = viewModel.selectedType,
        state = viewModel.orders.state,
        onSelectType = { viewModel.select(it) },
        onRefresh = { viewModel.refresh() },
        onLoadMore = { viewModel.loadMore() },
        onOpen = onOpen,
        onBack = onBack,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OrderHistoryContent(
    types: List<OrderType>,
    selectedType: OrderType,
    state: PaginatedListState<OrderDTO>,
    onSelectType: (OrderType) -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onOpen: (String) -> Unit,
    onBack: () -> Unit,
) {
    Column(Modifier.fillMaxSize().background(FlykColors.Canvas)) {
        DecoTopBar("Orders & Rentals", onBack)
        SegmentedPicker(
            options = types,
            selected = selectedType,
            label = { if (it == OrderType.RENTAL) "Rentals" else "Purchases" },
            onSelect = onSelectType,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
        when {
            !state.hasLoaded && state.isLoading -> CenteredSpinner()
            state.items.isEmpty() && state.error != null -> LoadErrorNotice(state.error, onRefresh)
            else -> PullToRefreshBox(isRefreshing = state.isRefreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
                if (state.items.isEmpty()) {
                    // Scrollable, so it can be pulled to refresh.
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        QuietNotice(
                            if (selectedType == OrderType.RENTAL) Icons.Outlined.History else Icons.Outlined.ShoppingBag,
                            if (selectedType == OrderType.RENTAL) "No rentals yet" else "No purchases yet",
                        )
                    }
                } else {
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
                    ) {
                        state.error?.let { message -> item(key = "error") { ErrorBanner(message, Modifier.padding(bottom = 12.dp)) } }
                        itemsIndexed(state.items, key = { _, order -> order.id }) { index, order ->
                            OrderRow(order, first = index == 0, last = index == state.items.lastIndex, onOpen = onOpen)
                        }
                        item(key = "footer") { LoadMoreFooter(state, onLoadMore) }
                    }
                }
            }
        }
    }
}

/** One order as a segment of iOS's inset grouped list: white, rounded at the list's ends. */
@Composable
private fun OrderRow(order: OrderDTO, first: Boolean, last: Boolean, onOpen: (String) -> Unit) {
    val top = if (first) 10.dp else 0.dp
    val bottom = if (last) 10.dp else 0.dp
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom))
            .background(FlykColors.GroupedCard),
    ) {
        if (!first) GroupedDivider(Modifier.padding(start = 16.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClickLabel = "Open order") { onOpen(order.id) }
                .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            order.itemThumbnailUrl?.let { OrderThumbnail(it, 50.dp, 72.dp) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    order.displayTitle,
                    style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold),
                    color = FlykColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    order.formatEnum?.let { Pill(it.displayName) }
                    StatusBadge(order.orderStatus.displayName, order.orderStatus.color)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(DateFormatting.displayDate(order.orderDate), style = FlykType.Caption, color = FlykColors.InkMuted)
                    Spacer(Modifier.weight(1f))
                    Text(formatUsd(order.price), style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold), color = FlykColors.Ink)
                }
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = FlykColors.GroupedSecondaryText,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

// MARK: Order detail

/** One order (blueprint §10.19, iOS `OrderDetailView`). [onFileDispute] takes the order's id. */
@Composable
fun OrderDetailScreen(viewModel: OrderDetailViewModel, onFileDispute: (String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().background(FlykColors.Canvas)) {
        DecoTopBar("Order Detail", onBack)
        val order = viewModel.order
        val error = viewModel.errorMessage
        when {
            order == null && error != null -> LoadErrorNotice(error, onRetry = { viewModel.load() })
            order == null -> CenteredSpinner()
            else -> OrderDetailContent(
                order = order,
                onCopyTracking = { tracking ->
                    context.getSystemService(ClipboardManager::class.java)
                        ?.setPrimaryClip(ClipData.newPlainText("Tracking number", tracking))
                    // Android 13 and later confirm a copy themselves.
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) viewModel.showTrackingCopied()
                },
                onFileDispute = { onFileDispute(order.id) },
            )
        }
    }
}

@Composable
internal fun OrderDetailContent(order: OrderDetailDTO, onCopyTracking: (String) -> Unit, onFileDispute: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
        ItemSection(order)
        Rule()
        DetailSection("Price Breakdown") {
            PriceRow("Item", order.price)
            PriceRow("Shipping", order.shippingCost)
            PriceRow("Tax", order.tax)
            PriceRow("Fees", order.fees)
            HorizontalDivider(Modifier.padding(vertical = 4.dp), thickness = 0.5.dp, color = FlykColors.Ink.copy(alpha = 0.12f))
            Row {
                Text("Total", style = FlykType.Subheadline.copy(fontWeight = FontWeight.Bold), color = FlykColors.Ink)
                Spacer(Modifier.weight(1f))
                Text(formatUsd(order.total), style = FlykType.Subheadline.copy(fontWeight = FontWeight.Bold), color = FlykColors.Brass)
            }
        }
        if (order.sellerName != null || order.buyerName != null) {
            Rule()
            DetailSection("Transaction Info") {
                order.sellerName?.let { LabeledRow("Seller", it) }
                order.buyerName?.let { LabeledRow("Buyer", it) }
            }
        }
        order.trackingNumber?.takeIf { it.isNotBlank() }?.let { tracking ->
            Rule()
            DetailSection("Tracking") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 40.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(role = Role.Button, onClickLabel = "Copy tracking number") { onCopyTracking(tracking) },
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.LocalShipping, contentDescription = null, tint = FlykColors.Brass, modifier = Modifier.size(20.dp))
                    Text(tracking, Modifier.weight(1f), style = FlykType.Subheadline.copy(fontWeight = FontWeight.Medium), color = FlykColors.Ink)
                    Icon(Icons.Outlined.ContentCopy, contentDescription = null, tint = FlykColors.InkMuted, modifier = Modifier.size(16.dp))
                }
            }
        }
        if (order.timeline.isNotEmpty()) {
            Rule()
            DetailSection("Timeline", spacing = 0.dp) {
                Spacer(Modifier.height(12.dp))
                order.timeline.forEachIndexed { index, entry -> TimelineStep(entry, isLast = index == order.timeline.lastIndex) }
            }
        }
        if (order.isRental) {
            Rule()
            DetailSection("Rental Details", spacing = 10.dp) {
                LabeledRow("Start", DateFormatting.displayDate(order.rentalStartDate), valueWeight = FontWeight.Normal)
                LabeledRow("Due", DateFormatting.displayDate(order.rentalDueDate), valueWeight = FontWeight.Normal)
                order.lateFeePerDay?.let { LabeledRow("Late Fee/Day", formatUsd(it), valueWeight = FontWeight.Normal) }
            }
        }
        if (order.canDispute) {
            Rule()
            DetailSection("Actions", spacing = 12.dp) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(FlykColors.DangerRed.copy(alpha = 0.1f))
                        .clickable(role = Role.Button, onClick = onFileDispute)
                        .padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.Feedback, contentDescription = null, tint = FlykColors.DangerRed, modifier = Modifier.size(18.dp))
                    Text("File Dispute", style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold), color = FlykColors.DangerRed)
                }
            }
        }
    }
}

@Composable
private fun ItemSection(order: OrderDetailDTO) {
    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        order.itemThumbnailUrl?.let { OrderThumbnail(it, 80.dp, 116.dp) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(order.displayTitle, style = FlykType.Headline, color = FlykColors.Ink)
            val pills = listOfNotNull(order.formatEnum?.displayName, order.conditionEnum?.displayName)
            if (pills.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { pills.forEach { Pill(it) } }
            }
            StatusBadge(order.orderStatus.displayName, order.orderStatus.color)
            Text(DateFormatting.displayDate(order.orderDate), style = FlykType.Caption, color = FlykColors.InkMuted)
        }
    }
}

@Composable
private fun DetailSection(title: String, spacing: Dp = 8.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(spacing)) {
        CapsHeader(title)
        content()
    }
}

@Composable
private fun Rule() {
    Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(1.dp).background(FlykColors.Ink.copy(alpha = 0.08f)))
}

@Composable
private fun PriceRow(label: String, amount: Double) {
    LabeledRow(label, formatUsd(amount), valueWeight = FontWeight.Normal)
}

@Composable
private fun LabeledRow(label: String, value: String, valueWeight: FontWeight = FontWeight.Medium) {
    Row {
        Text(label, style = FlykType.Subheadline, color = FlykColors.InkMuted)
        Spacer(Modifier.weight(1f))
        Text(value, style = FlykType.Subheadline.copy(fontWeight = valueWeight), color = FlykColors.Ink)
    }
}

/** A step: a dot (brass once done) joined to the next by a line, beside its label and time. */
@Composable
private fun TimelineStep(entry: OrderTimelineEntry, isLast: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.width(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(12.dp).clip(CircleShape).background(if (entry.isCompleted) FlykColors.Brass else FlykColors.Ink.copy(alpha = 0.15f)))
            if (!isLast) {
                Box(
                    Modifier
                        .width(2.dp)
                        .height(28.dp)
                        .background(if (entry.isCompleted) FlykColors.Brass.copy(alpha = 0.4f) else FlykColors.Ink.copy(alpha = 0.1f)),
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                entry.label,
                style = FlykType.Subheadline.copy(fontWeight = if (entry.isCompleted) FontWeight.SemiBold else FontWeight.Normal),
                color = if (entry.isCompleted) FlykColors.Ink else FlykColors.InkMuted,
            )
            entry.date?.let { Text(DateFormatting.displayDateTime(it), style = FlykType.Caption, color = FlykColors.InkMuted) }
        }
    }
}

// MARK: Previews

private val PreviewOrder = OrderDetailDTO(
    id = "o1", type = "RENTAL", status = "DELIVERED", itemTitle = "Twin Peaks: The Return", itemThumbnailUrl = null,
    mediaFormat = "BLURAY", condition = "LIKE_NEW", price = 12.0, shippingCost = 4.5, tax = 1.2, fees = 0.0,
    orderDate = "2026-10-01T18:00:00Z", trackingNumber = "1Z999AA10123456784", sellerName = "dale", buyerName = "ada",
    timeline = listOf(
        OrderTimelineEntry("t1", "Ordered", "2026-10-01T18:00:00Z", isCompleted = true),
        OrderTimelineEntry("t2", "Shipped", "2026-10-02T09:30:00Z", isCompleted = true),
        OrderTimelineEntry("t3", "Returned", null, isCompleted = false),
    ),
    rentalStartDate = "2026-10-03T00:00:00Z", rentalDueDate = "2026-10-17T00:00:00Z", lateFeePerDay = 1.5,
)

@Preview(showBackground = true, backgroundColor = 0xFFFAF7F0, widthDp = 400, heightDp = 1100)
@Composable
private fun OrderDetailPreview() {
    FlykPicksTheme { OrderDetailContent(PreviewOrder, onCopyTracking = {}, onFileDispute = {}) }
}

@Preview(showBackground = true, backgroundColor = 0xFFFAF7F0, widthDp = 400)
@Composable
private fun OrderHistoryPreview() {
    FlykPicksTheme {
        OrderHistoryContent(
            types = listOf(OrderType.SALE, OrderType.RENTAL),
            selectedType = OrderType.SALE,
            state = PaginatedListState(
                items = listOf(
                    OrderDTO("o1", "SALE", "SHIPPED", "Mulholland Drive", null, "BLURAY", 18.0, "2026-10-01T18:00:00Z", null),
                    OrderDTO("o2", "SALE", "PENDING_PAYMENT", null, null, null, 9.5, "2026-10-05T18:00:00Z", null),
                ),
                page = 1,
                totalPages = 1,
            ),
            onSelectType = {}, onRefresh = {}, onLoadMore = {}, onOpen = {}, onBack = {},
        )
    }
}
