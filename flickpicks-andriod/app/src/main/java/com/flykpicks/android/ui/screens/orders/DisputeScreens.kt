package com.flykpicks.android.ui.screens.orders

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Photo
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.flykpicks.android.model.enums.DisputeStatus
import com.flykpicks.android.model.profile.DisputeDTO
import com.flykpicks.android.model.profile.DisputeDetailDTO
import com.flykpicks.android.model.profile.DisputeMessageDTO
import com.flykpicks.android.model.profile.DisputeOrderSummary
import com.flykpicks.android.ui.components.CenteredSpinner
import com.flykpicks.android.ui.components.QuietNotice
import com.flykpicks.android.ui.components.ChoiceChips
import com.flykpicks.android.ui.components.DecoTopBar
import com.flykpicks.android.ui.components.ErrorBanner
import com.flykpicks.android.ui.components.LoadErrorNotice
import com.flykpicks.android.ui.components.LoadMoreFooter
import com.flykpicks.android.ui.components.StatusBadge
import com.flykpicks.android.ui.screens.library.formatUsd
import com.flykpicks.android.ui.theme.FlykColors
import com.flykpicks.android.ui.theme.FlykPicksTheme
import com.flykpicks.android.ui.theme.FlykType
import com.flykpicks.android.util.DateFormatting
import com.flykpicks.android.util.PaginatedListState

// MARK: Dispute list

/** The buyer's disputes (blueprint §10.20, iOS `DisputeListView`). [onOpen] takes the dispute's id. */
@Composable
fun DisputeListScreen(
    viewModel: DisputeListViewModel,
    onOpen: (String) -> Unit,
    onFileDispute: () -> Unit,
    onBack: () -> Unit,
) {
    DisputeListContent(
        statuses = viewModel.statuses,
        selectedStatus = viewModel.selectedStatus,
        state = viewModel.disputes.state,
        onSelectStatus = { viewModel.select(it) },
        onRefresh = { viewModel.refresh() },
        onLoadMore = { viewModel.loadMore() },
        onOpen = onOpen,
        onFileDispute = onFileDispute,
        onBack = onBack,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DisputeListContent(
    statuses: List<DisputeStatus?>,
    selectedStatus: DisputeStatus?,
    state: PaginatedListState<DisputeDTO>,
    onSelectStatus: (DisputeStatus?) -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onOpen: (String) -> Unit,
    onFileDispute: () -> Unit,
    onBack: () -> Unit,
) {
    Column(Modifier.fillMaxSize().background(FlykColors.Canvas)) {
        DecoTopBar("Disputes", onBack) {
            IconButton(onClick = onFileDispute) {
                Icon(Icons.Filled.AddCircle, contentDescription = "File New Dispute", tint = FlykColors.Brass)
            }
        }
        // iOS fits All and five statuses into one segmented control; they don't fit a phone here.
        ChoiceChips(
            options = statuses,
            selected = selectedStatus,
            label = { it?.displayName ?: "All" },
            onSelect = onSelectStatus,
            modifier = Modifier.padding(vertical = 10.dp),
        )
        when {
            !state.hasLoaded && state.isLoading -> CenteredSpinner()
            state.items.isEmpty() && state.error != null -> LoadErrorNotice(state.error, onRefresh)
            else -> PullToRefreshBox(isRefreshing = state.isRefreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
                if (state.items.isEmpty()) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        QuietNotice(
                            Icons.Filled.Verified,
                            if (selectedStatus == null) "No disputes — we hope it stays that way!" else "No disputes with this status.",
                            iconTint = FlykColors.Brass.copy(alpha = 0.5f),
                        )
                    }
                } else {
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        state.error?.let { message -> item(key = "error") { ErrorBanner(message) } }
                        items(state.items, key = { it.id }) { dispute -> DisputeRow(dispute, onOpen) }
                        item(key = "footer") { LoadMoreFooter(state, onLoadMore) }
                    }
                }
            }
        }
    }
}

@Composable
private fun DisputeRow(dispute: DisputeDTO, onOpen: (String) -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .plainCard()
            .clickable(role = Role.Button, onClickLabel = "Open dispute") { onOpen(dispute.id) }
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                dispute.disputeReason.displayName,
                Modifier.weight(1f),
                style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold),
                color = FlykColors.Ink,
            )
            StatusBadge(dispute.disputeStatus.displayName, dispute.disputeStatus.color)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(Icons.Outlined.Inventory2, contentDescription = null, tint = FlykColors.InkMuted, modifier = Modifier.size(14.dp))
            Text("Order ${dispute.orderId.take(8)}…", style = FlykType.Caption, color = FlykColors.InkMuted)
            Spacer(Modifier.weight(1f))
            Text(DateFormatting.displayDate(dispute.createdAt), style = FlykType.Caption, color = FlykColors.InkMuted)
        }
    }
}

// MARK: Dispute detail

/** One dispute (blueprint §10.21, iOS `DisputeDetailView`), read-only: the backend can't act on disputes yet. */
@Composable
fun DisputeDetailScreen(viewModel: DisputeDetailViewModel, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().background(FlykColors.Canvas)) {
        DecoTopBar("Dispute", onBack)
        val dispute = viewModel.dispute
        val error = viewModel.errorMessage
        when {
            dispute == null && error != null -> LoadErrorNotice(error, onRetry = { viewModel.load() })
            dispute == null -> CenteredSpinner()
            else -> DisputeDetailContent(dispute)
        }
    }
}

@Composable
internal fun DisputeDetailContent(dispute: DisputeDetailDTO) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusBadge(dispute.disputeStatus.displayName, dispute.disputeStatus.color)
            Spacer(Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.End) {
                Text("Filed ${DateFormatting.displayDate(dispute.createdAt)}", style = FlykType.Caption, color = FlykColors.InkMuted)
                dispute.resolvedAt?.let {
                    Text("Resolved ${DateFormatting.displayDate(it)}", style = FlykType.Caption, color = FlykColors.InkMuted)
                }
            }
        }
        dispute.orderSummary?.let { OrderSummaryCard(it) }
        Column(Modifier.fillMaxWidth().plainCard().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CapsHeader("Reason")
            Text(dispute.disputeReason.displayName, style = FlykType.Subheadline.copy(fontWeight = FontWeight.Medium), color = FlykColors.Ink)
            dispute.description?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = FlykType.Subheadline, color = FlykColors.InkMuted)
            }
            // iOS doesn't show what was asked for; the blueprint does.
            CapsHeader("Desired Resolution", Modifier.padding(top = 6.dp))
            Text(dispute.resolutionType.displayName, style = FlykType.Subheadline.copy(fontWeight = FontWeight.Medium), color = FlykColors.Ink)
        }
        if (dispute.photoUrls.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CapsHeader("Evidence")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    dispute.photoUrls.forEach { EvidencePhoto(it) }
                }
            }
        }
        if (dispute.messages.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CapsHeader("Messages")
                dispute.messages.forEach { MessageBubble(it) }
            }
        }
    }
}

@Composable
private fun OrderSummaryCard(summary: DisputeOrderSummary) {
    Column(Modifier.fillMaxWidth().plainCard().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CapsHeader("Order")
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            summary.itemThumbnailUrl?.let { OrderThumbnail(it, 56.dp, 80.dp) }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    summary.displayTitle,
                    style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold),
                    color = FlykColors.Ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(formatUsd(summary.price), style = FlykType.Subheadline, color = FlykColors.Brass)
                Text(DateFormatting.displayDate(summary.orderDate), style = FlykType.Caption, color = FlykColors.InkMuted)
            }
        }
    }
}

/** A photo, over a placeholder that shows while it loads or if it can't. */
@Composable
private fun EvidencePhoto(url: String) {
    val shape = RoundedCornerShape(6.dp)
    Box(Modifier.size(120.dp).clip(shape).background(FlykColors.Ink.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) {
        Icon(Icons.Outlined.Photo, contentDescription = null, tint = FlykColors.InkMuted)
        AsyncImage(model = url, contentDescription = "Evidence photo", modifier = Modifier.matchParentSize(), contentScale = ContentScale.Crop)
    }
}

/** The buyer's messages on the right in brass, everyone else's on the left (iOS: any role but "buyer"). */
@Composable
private fun MessageBubble(message: DisputeMessageDTO) {
    val fromBuyer = message.senderRole.equals("buyer", ignoreCase = true)
    Box(Modifier.fillMaxWidth(), contentAlignment = if (fromBuyer) Alignment.CenterEnd else Alignment.CenterStart) {
        Column(
            Modifier.widthIn(max = 300.dp),
            horizontalAlignment = if (fromBuyer) Alignment.End else Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                listOfNotNull(message.senderName, message.sentAt?.let(DateFormatting::displayDate)).joinToString(" · "),
                style = FlykType.Caption2.copy(fontWeight = FontWeight.SemiBold),
                color = FlykColors.InkMuted,
            )
            Text(
                message.content,
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (fromBuyer) FlykColors.Brass.copy(alpha = 0.12f) else FlykColors.Ink.copy(alpha = 0.06f))
                    .padding(10.dp),
                style = FlykType.Subheadline,
                color = FlykColors.Ink,
            )
        }
    }
}

// MARK: Previews

@Preview(showBackground = true, backgroundColor = 0xFFFAF7F0, widthDp = 400)
@Composable
private fun DisputeListPreview() {
    FlykPicksTheme {
        DisputeListContent(
            statuses = listOf(null) + DisputeStatus.entries,
            selectedStatus = null,
            state = PaginatedListState(
                items = listOf(
                    DisputeDTO("d1", "3f2a9c1e-77", "DAMAGED", "Cracked case.", "OPEN", "REPLACEMENT", "2026-10-09T12:00:00Z", null),
                    DisputeDTO("d2", "8b1d0e44-12", "NEVER_RECEIVED", null, "UNDER_REVIEW", "FULL_REFUND", "2026-09-20T12:00:00Z", null),
                ),
                page = 1,
                totalPages = 2,
            ),
            onSelectStatus = {}, onRefresh = {}, onLoadMore = {}, onOpen = {}, onFileDispute = {}, onBack = {},
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFFFAF7F0, widthDp = 400, heightDp = 900)
@Composable
private fun DisputeDetailPreview() {
    FlykPicksTheme {
        DisputeDetailContent(
            DisputeDetailDTO(
                id = "d1", orderId = "o1", reason = "DAMAGED", description = "The case arrived cracked and disc 2 is scratched.",
                status = "UNDER_REVIEW", desiredResolution = "REPLACEMENT", createdAt = "2026-10-09T12:00:00Z", resolvedAt = null,
                messages = listOf(
                    DisputeMessageDTO("m1", "ada", "buyer", "Photos attached.", "2026-10-09T12:05:00Z"),
                    DisputeMessageDTO("m2", "FlykPicks Support", "admin", "Thanks, we're looking into it.", "2026-10-10T09:00:00Z"),
                ),
                orderSummary = DisputeOrderSummary("o1", "Twin Peaks: The Return", null, 42.0, "2026-10-01T18:00:00Z"),
            ),
        )
    }
}
