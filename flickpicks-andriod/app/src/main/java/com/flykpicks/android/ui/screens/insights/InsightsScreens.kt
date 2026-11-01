package com.flykpicks.android.ui.screens.insights

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.flykpicks.android.model.enums.ItemCondition
import com.flykpicks.android.model.enums.MediaFormat
import com.flykpicks.android.model.profile.SellerDashboardDTO
import com.flykpicks.android.model.profile.SellerReviewDTO
import com.flykpicks.android.ui.components.AsyncPosterImage
import com.flykpicks.android.ui.components.CenteredSpinner
import com.flykpicks.android.ui.components.DecoTopBar
import com.flykpicks.android.ui.components.LoadErrorNotice
import com.flykpicks.android.ui.components.QuietNotice
import com.flykpicks.android.ui.screens.library.formatUsd
import com.flykpicks.android.ui.theme.FlykColors
import com.flykpicks.android.ui.theme.FlykPicksTheme
import com.flykpicks.android.ui.theme.FlykType
import com.flykpicks.android.util.DateFormatting
import java.util.Locale

private val CardShape = RoundedCornerShape(14.dp)

private fun Modifier.surfaceCard(): Modifier = this.clip(CardShape).background(FlykColors.Surface)

// MARK: Seller dashboard

/** The seller's dashboard (blueprint §10.22, iOS `SellerDashboardView`). */
@Composable
fun SellerDashboardScreen(viewModel: SellerDashboardViewModel, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().background(FlykColors.Canvas)) {
        DecoTopBar("Seller Dashboard", onBack)
        val dashboard = viewModel.dashboard
        val error = viewModel.errorMessage
        when {
            dashboard == null && error != null -> LoadErrorNotice(error, onRetry = { viewModel.load() })
            dashboard == null -> CenteredSpinner()
            else -> SellerDashboardContent(dashboard)
        }
    }
}

@Composable
internal fun SellerDashboardContent(dashboard: SellerDashboardDTO) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                StatCard("${dashboard.totalSales}", "Total Sales", Modifier.weight(1f))
                StatCard("${dashboard.activeListings}", "Active Listings", Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                StatCard(
                    if (dashboard.hasRating) String.format(Locale.getDefault(), "%.1f", dashboard.averageRating) else "—",
                    "Avg Rating",
                    Modifier.weight(1f),
                )
                StatCard(formatUsd(dashboard.revenue), dashboard.revenueLabel, Modifier.weight(1f))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Recent Reviews", style = FlykType.Headline, color = FlykColors.Ink)
            if (dashboard.recentReviews.isEmpty()) {
                Text(
                    "No reviews yet",
                    Modifier.fillMaxWidth().padding(16.dp),
                    style = FlykType.Body,
                    color = FlykColors.InkMuted,
                    textAlign = TextAlign.Center,
                )
            } else {
                dashboard.recentReviews.forEach { ReviewCard(it) }
            }
        }
    }
}

@Composable
private fun ReviewCard(review: SellerReviewDTO) {
    Column(Modifier.fillMaxWidth().surfaceCard().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                review.buyerName?.takeIf { it.isNotBlank() } ?: "A buyer",
                Modifier.weight(1f),
                style = FlykType.Subheadline.copy(fontWeight = FontWeight.Bold),
                color = FlykColors.Ink,
            )
            Stars(review.rating)
        }
        review.comment?.takeIf { it.isNotBlank() }?.let { Text(it, style = FlykType.Caption, color = FlykColors.InkMuted) }
        review.date?.let { Text(DateFormatting.displayDate(it), style = FlykType.Caption2, color = FlykColors.InkMuted) }
    }
}

@Composable
private fun Stars(rating: Int) {
    val filled = rating.coerceIn(0, 5)
    Row(
        Modifier.clearAndSetSemantics { contentDescription = "$filled out of 5 stars" },
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        repeat(5) { i ->
            Icon(
                if (i < filled) Icons.Filled.Star else Icons.Outlined.StarOutline,
                contentDescription = null,
                tint = FlykColors.Brass,
                modifier = Modifier.size(12.dp),
            )
        }
    }
}

/** A number in brass over its label, on a cream card. */
@Composable
private fun StatCard(value: String, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier.surfaceCard().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(value, style = FlykType.Title2.copy(fontWeight = FontWeight.Bold), color = FlykColors.Brass, maxLines = 1)
        Text(label, style = FlykType.Caption, color = FlykColors.InkMuted, textAlign = TextAlign.Center)
    }
}

// MARK: Collection insights

/** Collection Insights (blueprint §10.23, iOS `CollectionInsightsView`), from the library. */
@Composable
fun CollectionInsightsScreen(viewModel: CollectionInsightsViewModel, onBack: () -> Unit) {
    val library by viewModel.libraryState.collectAsStateWithLifecycle()
    val insights by viewModel.insights.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().background(FlykColors.Canvas)) {
        DecoTopBar("Collection Insights", onBack)
        when {
            library.items.isEmpty() && library.errorMessage != null -> LoadErrorNotice(checkNotNull(library.errorMessage), onRetry = { viewModel.load() })
            library.items.isEmpty() && !library.hasLoaded -> CenteredSpinner()
            library.items.isEmpty() -> QuietNotice(Icons.Outlined.Inventory2, "Add titles to your library to see insights here.")
            else -> CollectionInsightsContent(insights)
        }
    }
}

@Composable
internal fun CollectionInsightsContent(insights: CollectionInsights) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                StatCard(insights.totalValue?.let { formatUsd(it, wholeDollars = true) } ?: "—", "Est. Value", Modifier.weight(1f))
                StatCard("${insights.totalItems}", "Total Items", Modifier.weight(1f))
            }
            // Placeholder appraisals aren't counted, so say how much of the library the estimate covers.
            if (insights.appraisedItems < insights.totalItems) {
                Text(
                    if (insights.appraisedItems == 0) {
                        "No items have an appraisal yet."
                    } else {
                        "Estimated from the ${insights.appraisedItems} of ${insights.totalItems} items with an appraisal."
                    },
                    style = FlykType.Caption,
                    color = FlykColors.InkMuted,
                )
            }
        }
        Breakdown("By Format", insights.formats.map { it.first.displayName to it.second }, FlykColors.Brass, labelWidth = 60.dp)
        Breakdown("By Genre", insights.genres, FlykColors.Sapphire, labelWidth = 80.dp)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Most Valuable", style = FlykType.Headline, color = FlykColors.Ink)
            if (insights.mostValuable.isEmpty()) {
                Text("No appraisals yet", style = FlykType.Body, color = FlykColors.InkMuted)
            } else {
                insights.mostValuable.forEach { ValuableRow(it) }
            }
        }
    }
}

/** Bars for each entry, the longest the largest count (iOS's bars). */
@Composable
private fun Breakdown(title: String, entries: List<Pair<String, Int>>, color: Color, labelWidth: Dp) {
    val most = entries.maxOfOrNull { it.second }?.coerceAtLeast(1) ?: 1
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = FlykType.Headline, color = FlykColors.Ink)
        entries.forEach { (label, count) ->
            Row(
                Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, Modifier.width(labelWidth), style = FlykType.Caption, color = FlykColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(Modifier.weight(1f).height(20.dp)) {
                    Box(Modifier.fillMaxWidth(count.toFloat() / most).fillMaxHeight().clip(RoundedCornerShape(4.dp)).background(color))
                }
                Text("$count", Modifier.width(30.dp), style = FlykType.Caption, color = FlykColors.InkMuted, textAlign = TextAlign.End)
            }
        }
    }
}

@Composable
private fun ValuableRow(copy: ValuableCopy) {
    Row(
        Modifier.fillMaxWidth().surfaceCard().padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncPosterImage(copy.posterUrl, copy.titleId, Modifier.size(40.dp, 56.dp).clip(RoundedCornerShape(4.dp)))
        Column(Modifier.weight(1f)) {
            Text(copy.title, style = FlykType.Subheadline, color = FlykColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${copy.format.displayName} · ${copy.condition.displayName}", style = FlykType.Caption, color = FlykColors.InkMuted)
            Text("${formatUsd(copy.value, wholeDollars = true)} est.", style = FlykType.Caption, color = FlykColors.Brass)
        }
        Spacer(Modifier.width(4.dp))
    }
}

// MARK: Previews

@Preview(showBackground = true, backgroundColor = 0xFFFAF7F0, widthDp = 400, heightDp = 800)
@Composable
private fun SellerDashboardPreview() {
    FlykPicksTheme {
        SellerDashboardContent(
            SellerDashboardDTO(
                totalSales = 34, activeListings = 12, averageRating = 4.7, revenue = 847.5, revenuePeriod = "last_30_days",
                recentReviews = listOf(SellerReviewDTO("r1", "FilmFan42", 5, "Perfect condition, fast shipping!", "2026-05-19")),
            ),
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFFFAF7F0, widthDp = 400, heightDp = 900)
@Composable
private fun CollectionInsightsPreview() {
    FlykPicksTheme {
        CollectionInsightsContent(
            CollectionInsights(
                totalItems = 30, totalValue = 2340.0, appraisedItems = 22,
                formats = listOf(MediaFormat.BLURAY to 18, MediaFormat.DVD to 9, MediaFormat.UHD_4K to 3),
                genres = listOf("Drama" to 12, "Sci-Fi & Fantasy" to 8, "Crime" to 6),
                mostValuable = listOf(ValuableCopy("t1", "Akira", null, MediaFormat.UHD_4K, ItemCondition.LIKE_NEW, 185.0)),
            ),
        )
    }
}
