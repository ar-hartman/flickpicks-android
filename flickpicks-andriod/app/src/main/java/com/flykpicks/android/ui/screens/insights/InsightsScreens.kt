package com.flykpicks.android.ui.screens.insights

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import com.flykpicks.android.model.profile.CollectionInsightsResponse
import com.flykpicks.android.model.profile.FormatCount
import com.flykpicks.android.model.profile.FranchiseProgress
import com.flykpicks.android.model.profile.GenreCount
import com.flykpicks.android.model.profile.SellerDashboardDTO
import com.flykpicks.android.model.profile.SellerReviewDTO
import com.flykpicks.android.model.profile.ThemeProgress
import com.flykpicks.android.model.profile.ThemeTitle
import com.flykpicks.android.model.profile.ValuableCopy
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
import kotlin.math.floor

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

/** Collection Insights (blueprint §10.23, iOS `CollectionInsightsView`): EP-088's counts (CLI-38). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollectionInsightsScreen(
    viewModel: CollectionInsightsViewModel,
    onBack: () -> Unit,
    onOpenTitle: (String) -> Unit,
    onOpenOwnedTitle: (String) -> Unit,
) {
    val insights = viewModel.insights
    val error = viewModel.errorMessage
    Column(Modifier.fillMaxSize().background(FlykColors.Canvas)) {
        DecoTopBar("Collection Insights", onBack)
        PullToRefreshBox(
            isRefreshing = viewModel.isLoading && insights != null,
            onRefresh = { viewModel.load() },
            modifier = Modifier.fillMaxSize(),
        ) {
            when {
                insights == null && error != null -> LoadErrorNotice(error, onRetry = { viewModel.load() })
                insights == null -> CenteredSpinner()
                insights.titles == 0 -> QuietNotice(Icons.Outlined.Inventory2, "Add titles to your library to see insights here.")
                else -> CollectionInsightsContent(insights, viewModel.editionLabels, onOpenTitle, onOpenOwnedTitle)
            }
        }
    }
}

@Composable
/**
 * [onOpenTitle] opens a catalog title, such as a theme's missing one. [onOpenOwnedTitle] opens a
 * most-valuable copy, which the user owns, on the library's title screen, so the open counts as a
 * library view (user, 2026-12-24).
 */
internal fun CollectionInsightsContent(
    insights: CollectionInsightsResponse,
    editionLabels: Map<String, String> = emptyMap(),
    onOpenTitle: (String) -> Unit = {},
    onOpenOwnedTitle: (String) -> Unit = {},
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                StatCard("${insights.titles}", if (insights.titles == 1) "Title" else "Titles", Modifier.weight(1f))
                StatCard("${insights.items}", if (insights.items == 1) "Item" else "Items", Modifier.weight(1f))
                // No placeholder value: until a copy has a real appraisal there's nothing to sum.
                insights.value.total?.let { StatCard(insightsUsd(it), "Est. Value", Modifier.weight(1f)) }
            }
            Row {
                Text(
                    "${insights.movies} ${if (insights.movies == 1) "movie" else "movies"} · ${insights.series} series",
                    Modifier.weight(1f),
                    style = FlykType.Caption,
                    color = FlykColors.InkMuted,
                )
                if (insights.value.total != null && insights.value.appraisedItems < insights.items) {
                    Text("Value of ${InsightsText.items(insights.value.appraisedItems)} appraised", style = FlykType.Caption, color = FlykColors.InkMuted)
                }
            }
            InsightsText.pending(insights.pending)?.let { note ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Outlined.HourglassEmpty, contentDescription = null, tint = FlykColors.InkMuted, modifier = Modifier.size(14.dp))
                    Text(note, style = FlykType.Caption, color = FlykColors.InkMuted)
                }
            }
        }
        if (insights.themes.isNotEmpty()) {
            Section("Themes") { insights.themes.forEach { ThemeCard(it, onOpenTitle) } }
        }
        if (insights.labelLines.isNotEmpty()) {
            Section("Label Lines") { insights.labelLines.forEach { ThemeCard(it, onOpenTitle) } }
        }
        if (insights.franchises.isNotEmpty()) {
            Section("Franchises") { insights.franchises.forEach { FranchiseCard(it, onOpenTitle) } }
        }
        Breakdown("By Format", insights.formats.map { InsightsText.format(it.format) to it.items }, FlykColors.Brass)
        Breakdown("Editions", insights.editions.map { InsightsText.edition(it.edition, editionLabels) to it.items }, FlykColors.Jade)
        Breakdown("Labels", insights.labels.map { it.label to it.items }, FlykColors.Ember)
        Breakdown("By Genre", insights.genres.take(GENRE_ROWS).map { it.genre to it.titles }, FlykColors.Sapphire)
        Breakdown("By Decade", insights.decades.map { InsightsText.decade(it.decade) to it.titles }, FlykColors.Brass)
        Counts("Studios", insights.studios.map { (it.name ?: "Unnamed studio") to it.titles })
        Counts("Directors", insights.directors.map { it.name to it.titles })
        if (insights.mostValuable.isNotEmpty()) {
            Section("Most Valuable") { insights.mostValuable.forEach { ValuableRow(it, onOpenOwnedTitle) } }
        }
    }
}

/** iOS shows the first eight genres. */
private const val GENRE_ROWS = 8

/** "$40", "$41.50": cents only when there are some. */
internal fun insightsUsd(amount: Double, locale: Locale = Locale.getDefault()): String =
    formatUsd(amount, locale, wholeDollars = amount == floor(amount))

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = FlykType.Headline, color = FlykColors.Ink)
        content()
    }
}

@Composable
private fun ThemeCard(theme: ThemeProgress, onOpenTitle: (String) -> Unit) {
    ProgressCard(
        name = theme.name,
        description = theme.description,
        progress = InsightsText.progress(theme.owned, theme.total),
        fraction = theme.total?.takeIf { it > 0 }?.let { theme.owned.toFloat() / it },
        complete = theme.complete,
        missing = theme.missing.map { InsightsText.themeTitle(it) to it.flyksId },
        unlisted = InsightsText.unlistedMissing(theme.owned, theme.total, theme.missing.size),
        onOpenTitle = onOpenTitle,
    )
}

@Composable
private fun FranchiseCard(franchise: FranchiseProgress, onOpenTitle: (String) -> Unit) {
    ProgressCard(
        name = franchise.name ?: "Untitled franchise",
        description = null,
        progress = InsightsText.franchiseProgress(franchise),
        fraction = franchise.total?.takeIf { it > 0 }?.let { franchise.owned.toFloat() / it },
        complete = franchise.complete,
        missing = franchise.missing.map { InsightsText.franchiseTitle(it) to it.flyksId },
        unlisted = 0,
        onOpenTitle = onOpenTitle,
    )
}

/**
 * A theme's or franchise's row: its name and progress, with its missing titles to expand. A
 * missing title with a catalog id opens; one the catalog hasn't yet is only named.
 */
@Composable
private fun ProgressCard(
    name: String,
    description: String?,
    progress: String,
    fraction: Float?,
    complete: Boolean,
    missing: List<Pair<String, String?>>,
    unlisted: Int,
    onOpenTitle: (String) -> Unit,
) {
    var expanded by rememberSaveable(name) { mutableStateOf(false) }
    val accent = if (complete) FlykColors.Jade else FlykColors.Brass
    Column(Modifier.fillMaxWidth().surfaceCard().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(name, Modifier.weight(1f), style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold), color = FlykColors.Ink)
            if (complete) Icon(Icons.Filled.Verified, contentDescription = "Complete", tint = FlykColors.Jade, modifier = Modifier.size(16.dp))
            Text(progress, style = FlykType.Caption.copy(fontWeight = FontWeight.SemiBold), color = accent)
        }
        description?.takeIf { it.isNotBlank() }?.let { Text(it, style = FlykType.Caption, color = FlykColors.InkMuted) }
        fraction?.let {
            LinearProgressIndicator(
                progress = { it.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                color = accent,
                trackColor = FlykColors.Ink.copy(alpha = 0.08f),
                drawStopIndicator = {},
            )
        }
        if (missing.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Missing · ${missing.size + unlisted}", Modifier.weight(1f), style = FlykType.Caption.copy(fontWeight = FontWeight.Medium), color = FlykColors.Ink)
                Icon(
                    if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    contentDescription = if (expanded) "Hide missing titles" else "Show missing titles",
                    tint = FlykColors.Brass,
                )
            }
            if (expanded) {
                missing.forEach { (text, flyksId) ->
                    if (flyksId != null) {
                        Row(
                            Modifier.fillMaxWidth().clickable { onOpenTitle(flyksId) }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(text, Modifier.weight(1f), style = FlykType.Caption, color = FlykColors.Ink)
                            Icon(
                                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = FlykColors.Ink.copy(alpha = 0.35f),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    } else {
                        Text(text, Modifier.padding(vertical = 4.dp), style = FlykType.Caption, color = FlykColors.InkMuted)
                    }
                }
                if (unlisted > 0) Text("and $unlisted more", style = FlykType.Caption, color = FlykColors.InkMuted)
            }
        }
    }
}

/** Bars for each entry, the longest the largest count (iOS's bars). Nothing when empty. */
@Composable
private fun Breakdown(title: String, entries: List<Pair<String, Int>>, color: Color, labelWidth: Dp = 120.dp) {
    if (entries.isEmpty()) return
    val most = entries.maxOf { it.second }.coerceAtLeast(1)
    Section(title) {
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

/** Names with a title count, for studios and directors on two or more titles. Nothing when empty. */
@Composable
private fun Counts(title: String, rows: List<Pair<String, Int>>) {
    if (rows.isEmpty()) return
    Section(title) {
        Column(Modifier.fillMaxWidth().surfaceCard()) {
            rows.forEachIndexed { index, (name, titles) ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(name, Modifier.weight(1f), style = FlykType.Subheadline, color = FlykColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(InsightsText.titles(titles), style = FlykType.Caption, color = FlykColors.InkMuted)
                }
                if (index < rows.lastIndex) HorizontalDivider(Modifier.padding(horizontal = 12.dp), color = FlykColors.Ink.copy(alpha = 0.08f))
            }
        }
    }
}

@Composable
private fun ValuableRow(copy: ValuableCopy, onOpenOwnedTitle: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().surfaceCard().clickable { onOpenOwnedTitle(copy.flyksId) }.padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!copy.posterUrl.isNullOrEmpty()) {
            AsyncPosterImage(copy.posterUrl, Modifier.size(40.dp, 56.dp).clip(RoundedCornerShape(4.dp)))
        }
        Column(Modifier.weight(1f)) {
            Text(copy.title ?: "Untitled", style = FlykType.Subheadline, color = FlykColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${InsightsText.format(copy.format)} · ${InsightsText.condition(copy.condition)}", style = FlykType.Caption, color = FlykColors.InkMuted)
        }
        Text(insightsUsd(copy.value), style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold), color = FlykColors.Brass)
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
            CollectionInsightsResponse(
                titles = 24, movies = 20, series = 4, items = 30,
                formats = listOf(FormatCount("BLURAY", 18), FormatCount("DVD", 9), FormatCount("UNKNOWN", 3)),
                genres = listOf(GenreCount("Drama", 12), GenreCount("Science Fiction", 8)),
                themes = listOf(
                    ThemeProgress("t1", "Core Disney animated films", null, 2, 60, false, emptyList(),
                        listOf(ThemeTitle(408, "movie", "f1", "Snow White and the Seven Dwarfs", "1"))),
                ),
            ),
        )
    }
}
